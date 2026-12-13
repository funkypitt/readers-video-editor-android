package com.freedomfighter.readersvideoeditor.work

import android.content.Context
import android.net.Uri
import com.freedomfighter.readers.speech.audio.Decoder
import com.freedomfighter.readers.speech.whisper.Language
import com.freedomfighter.readers.speech.whisper.Models
import com.freedomfighter.readers.speech.whisper.Paragraphs
import com.freedomfighter.readers.speech.whisper.Prompts
import com.freedomfighter.readers.speech.whisper.Segment
import com.freedomfighter.readers.speech.whisper.Vad
import com.freedomfighter.readers.speech.whisper.Voices
import com.freedomfighter.readers.speech.whisper.WhisperSession
import com.freedomfighter.readersvideoeditor.cut.Cue
import com.freedomfighter.readersvideoeditor.cut.PcmFileSound
import com.freedomfighter.readersvideoeditor.cut.Pieces
import com.freedomfighter.readersvideoeditor.cut.Resampler
import com.freedomfighter.readersvideoeditor.cut.Spread
import com.freedomfighter.readersvideoeditor.cut.Token
import com.freedomfighter.readersvideoeditor.cut.Tokens
import com.freedomfighter.readersvideoeditor.data.Atomic
import com.freedomfighter.readersvideoeditor.data.Project
import com.freedomfighter.readersvideoeditor.data.Projects
import com.freedomfighter.readersvideoeditor.data.Stage
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream

/** Work refused before it starts, or stopped, for a reason the screen says in words. */
class Refused(val reason: Reason, val bytes: Long = 0, val detail: String = "") : Exception(reason.name) {
    /** LANGUAGE: the recording sounds plainly like [detail], not the language chosen; the person decides. */
    enum class Reason { NO_MODEL, NO_NETWORK, NO_MEMORY, NO_SPACE, SOURCE_GONE, NO_SPEECH, EMPTY_SRT, LANGUAGE }
}

/**
 * Preparing a project: the sound taken out of the file once, cut into pieces of about five
 * minutes at quiet points, each piece transcribed and written to its own file, then the page laid
 * out. Every step reads what the previous ones left on disk and skips what is already done, so
 * that work stopped anywhere — by the person, by the system, by a flat battery — loses at most
 * the piece in hand and picks up from there (CHANTIER.md §6).
 */
class Prepare(
    private val ctx: Context,
    private val projects: Projects,
    private val id: String,
    private val onProgress: (phase: String, percent: Int) -> Unit,
    private val cancelled: () -> Boolean,
) {
    private val project get() = projects.get(id) ?: throw IllegalStateException("project gone")
    private val pcm get() = projects.file(id, SOUND)
    private val piecesDir get() = File(projects.dir(id), "pieces")

    /** True when the project is ready; false when it was stopped on the way. */
    fun run(): Boolean {
        val p = project
        if (!Models.isDownloaded(ctx, Models.byKey(p.model))) throw Refused(Refused.Reason.NO_MODEL)
        if (!pcm.isFile) {
            if (Memory.freeBytes(ctx) < Memory.soundBytes(p.durationMs)) throw Refused(Refused.Reason.NO_SPACE, Memory.soundBytes(p.durationMs))
            projects.update(id) { it.copy(stage = Stage.EXTRACTING, error = "") }
            if (!extract(p)) return false
            projects.update(id) { it.copy(stage = Stage.EXTRACTED) }
        }
        if (cancelled()) return false
        val bounds = bounds()
        if (Memory.availableMb(ctx) < Memory.neededMb(p.model)) throw Refused(Refused.Reason.NO_MEMORY)
        projects.update(id) { it.copy(stage = Stage.TRANSCRIBING, error = "") }
        if (!transcribe(bounds)) return false
        onProgress(Live.LAYOUT, 100)
        layout(bounds)
        projects.update(id) { it.copy(stage = Stage.READY, error = "") }
        return true
    }

    /**
     * Places the words of an imported subtitle file (.srt / .vtt) onto the recording's sound
     * without running Whisper: extracts `audio16k.pcm` if not yet extracted, aligns the cues' words
     * to the voice moments and room floor, and marks the project ready.
     */
    fun importSrt(srtText: String): Boolean {
        val cues = Tokens.readSrt(srtText)
        if (cues.isEmpty()) throw Refused(Refused.Reason.EMPTY_SRT)
        val p = project
        if (!pcm.isFile) {
            if (Memory.freeBytes(ctx) < Memory.soundBytes(p.durationMs)) throw Refused(Refused.Reason.NO_SPACE, Memory.soundBytes(p.durationMs))
            projects.update(id) { it.copy(stage = Stage.EXTRACTING, error = "") }
            if (!extract(p)) return false
            projects.update(id) { it.copy(stage = Stage.EXTRACTED) }
        }
        if (cancelled()) return false
        onProgress(Live.LAYOUT, 100)
        val duration = (pcm.length() / 2) / 16_000.0
        val tokens = PcmFileSound(pcm).use { Tokens.fromCues(cues, it, duration) }
        if (tokens.none { it.text != null }) throw Refused(Refused.Reason.EMPTY_SRT)
        val paragraphs = com.freedomfighter.readersvideoeditor.cut.Ads.paragraphSpans(tokens).map { span ->
            val t = span.first
            if (t > 0 && tokens[t - 1].text == null) t - 1 else t
        }.let { (listOf(0) + it).distinct().sorted() }
        val tj = JSONArray()
        for (t in tokens) tj.put(JSONArray().put(t.text ?: JSONObject.NULL).put(t.start).put(t.end).put(t.sentence))
        Atomic.write(
            projects.file(id, TOKENS),
            JSONObject().put("tokens", tj).put("paragraphs", JSONArray(paragraphs)).put("estimated", true).toString(),
        )
        projects.update(id) { it.copy(stage = Stage.READY, error = "") }
        return true
    }

    /** The sound, mono 16 kHz, 16-bit, into `audio16k.pcm`: written whole or not at all. */
    private fun extract(p: Project): Boolean {
        val tmp = File(pcm.parentFile, pcm.name + ".tmp")
        onProgress(Live.EXTRACT, 0)
        var stopped = false
        try {
            FileOutputStream(tmp).use { fos ->
                val out = BufferedOutputStream(fos, 1 shl 20)
                var bytes = ByteArray(2 * 16_000 * 31)
                fun write(samples: FloatArray) {
                    val need = samples.size * 2
                    if (bytes.size < need) bytes = ByteArray(need)
                    for (i in samples.indices) {
                        val v = (samples[i] * 32768f).toInt().coerceIn(-32768, 32767)
                        bytes[2 * i] = v.toByte(); bytes[2 * i + 1] = (v shr 8).toByte()
                    }
                    out.write(bytes, 0, need)
                }
                // One resampler per rate: its filter runs on across pieces and flushes cleanly if rate shifts.
                var resampler: Resampler? = null
                Decoder.chunks(ctx, Uri.parse(p.sourceUri), 30, padTimeline = true) { samples, rate, startMs ->
                    if (cancelled()) { stopped = true; return@chunks false }
                    var rs = resampler
                    if (rs == null || rs.inRate != rate) {
                        rs?.let { write(it.finish()) }
                        rs = Resampler(rate, 16_000).also { resampler = it }
                    }
                    write(rs.push(samples))
                    if (p.durationMs > 0) onProgress(Live.EXTRACT, ((startMs * 100) / p.durationMs).toInt().coerceIn(0, 99))
                    true
                }
                resampler?.let { write(it.finish()) }
                out.flush()
                fos.fd.sync()
            }
        } catch (e: SecurityException) {
            tmp.delete(); throw Refused(Refused.Reason.SOURCE_GONE)
        } catch (e: java.io.FileNotFoundException) {
            tmp.delete(); throw Refused(Refused.Reason.SOURCE_GONE)
        } catch (e: Exception) {
            tmp.delete(); throw e
        }
        if (stopped || cancelled()) { tmp.delete(); return false }
        check(tmp.renameTo(pcm)) { "cannot write the sound" }
        return true
    }

    /** The pieces' bounds in samples, worked out once and kept: a piece must mean the same span after a restart. */
    private fun bounds(): List<Long> {
        val f = projects.file(id, "pieces.json")
        Atomic.read(f)?.let { text ->
            val a = JSONObject(text).getJSONArray("bounds")
            return (0 until a.length()).map { a.getLong(it) }
        }
        val b = PcmFileSound(pcm).use { Pieces.bounds(it) }
        Atomic.write(f, JSONObject().put("bounds", JSONArray(b)).toString())
        return b
    }

    private fun pieceFile(k: Int) = File(piecesDir, "%04d.json".format(k))

    /** Each piece not yet on disk, in order; false when stopped. */
    private fun transcribe(bounds: List<Long>): Boolean {
        val total = bounds.last().toDouble().coerceAtLeast(1.0)
        val todo = (0 until bounds.size - 1).filter { !pieceFile(it).isFile }
        if (todo.isEmpty()) return true
        val p = project
        var language = p.language.ifBlank { p.heardLanguage }.ifBlank { null }
        onProgress(Live.TRANSCRIBE, (bounds[todo.first()] * 100 / total).toInt())
        val handle = Models.open(ctx, Models.byKey(p.model)) ?: throw Refused(Refused.Reason.NO_MODEL)
        handle.use {
            PcmFileSound(pcm).use { sound ->
                WhisperSession(handle.path, Vad.modelPath(ctx), Voices.load(ctx)).use { session ->
                    // Before the first piece: which language is spoken, from several passages of
                    // speech — to tell whisper, or to check the one chosen by hand.
                    if (todo.first() == 0 && p.heardLanguage.isBlank() && !(p.language.isNotBlank() && p.languageSure)) {
                        onProgress(Live.LANGUAGE, 0)
                        val began = System.currentTimeMillis()
                        val heard = Language.detect(session, bounds.last(), { at, n -> sound.readFloats(at, n) }, cancelled) { pc ->
                            onProgress(Live.LANGUAGE, pc)
                        }
                        android.util.Log.i("Prepare", "language heard: ${heard?.language} " +
                            "${heard?.probs?.entries?.sortedByDescending { it.value }?.take(3)} over ${heard?.passages} passages, " +
                            "${System.currentTimeMillis() - began} ms; chosen '${p.language}'")
                        if (cancelled()) return false
                        if (p.language.isBlank()) {
                            if (heard != null) { language = heard.language; projects.update(id) { it.copy(heardLanguage = heard.language) } }
                        } else {
                            Language.suggest(p.language, heard)?.let { throw Refused(Refused.Reason.LANGUAGE, detail = it) }
                        }
                        onProgress(Live.TRANSCRIBE, 0)
                    }
                    for (k in todo) {
                        if (cancelled()) return false
                        val a = bounds[k]
                        val b = bounds[k + 1]
                        val samples = sound.readFloats(a, (b - a).toInt())
                        val previous = if (k > 0) readPiece(k - 1)?.first.orEmpty() else emptyList()
                        val prompt = if (previous.isEmpty()) Prompts.style(language)
                                     else Prompts.forPiece(language, previous.takeLast(12).joinToString(" ") { it.text })
                        val segs = session.run(samples, language, prompt, cancelled) { pc ->
                            onProgress(Live.TRANSCRIBE, ((a + (b - a) * pc / 100.0) * 100 / total).toInt().coerceIn(0, 99))
                        } ?: return false
                        if (cancelled()) return false
                        // Detection heard nothing it could name: the language whisper finds in the
                        // first piece holds for the rest, as on the desktop.
                        if (language == null) {
                            val heard = runCatching { session.language() }.getOrDefault("")
                            if (heard.isNotBlank()) { language = heard; projects.update(id) { it.copy(heardLanguage = heard) } }
                        }
                        val offset = a * 1000 / 16_000
                        writePiece(k, segs.map { it.copy(startMs = it.startMs + offset, endMs = it.endMs + offset) }, language.orEmpty())
                        onProgress(Live.TRANSCRIBE, (b * 100 / total).toInt().coerceIn(0, 99))
                    }
                }
            }
        }
        return true
    }

    private fun writePiece(k: Int, segs: List<Segment>, language: String) {
        val a = JSONArray()
        for (s in segs) a.put(JSONObject().put("startMs", s.startMs).put("endMs", s.endMs).put("text", s.text).put("newVoice", s.newVoice))
        Atomic.write(pieceFile(k), JSONObject().put("segments", a).put("language", language).toString())
    }

    private fun readPiece(k: Int): Pair<List<Segment>, String>? {
        val o = Atomic.read(pieceFile(k))?.let { JSONObject(it) } ?: return null
        val a = o.getJSONArray("segments")
        val segs = (0 until a.length()).map {
            val s = a.getJSONObject(it)
            Segment(s.getLong("startMs"), s.getLong("endMs"), s.getString("text"), s.optBoolean("newVoice"))
        }
        return segs to o.optString("language")
    }

    /**
     * Every piece's phrases → the tokens of the page: the words of each phrase spread over the
     * moments the voice speaks in it (CHANTIER.md §7), then where the paragraphs begin.
     */
    private fun layout(bounds: List<Long>) {
        val segments = (0 until bounds.size - 1).flatMap { readPiece(it)?.first.orEmpty() }
            .filter { it.text.isNotBlank() }
        val cues = segments.map { Cue(it.startMs / 1000.0, it.endMs / 1000.0, it.text.trim()) }
        val duration = bounds.last() / 16_000.0
        val tokens = PcmFileSound(pcm).use { Tokens.fromCues(cues, it, duration) }
        if (tokens.none { it.text != null }) throw Refused(Refused.Reason.NO_SPEECH)
        val starts = Paragraphs.starts(segments)
        val paragraphs = paragraphStarts(tokens, cues, starts)
        val tj = JSONArray()
        for (t in tokens) tj.put(JSONArray().put(t.text ?: JSONObject.NULL).put(t.start).put(t.end).put(t.sentence))
        Atomic.write(
            projects.file(id, TOKENS),
            JSONObject().put("tokens", tj).put("paragraphs", JSONArray(paragraphs)).put("estimated", true).toString(),
        )
    }

    companion object {
        const val SOUND = "audio16k.pcm"
        const val TOKENS = "tokens.json"

        /**
         * The token where each paragraph begins. The words of the page are the phrases' words in
         * order, so the n-th word token is the n-th word placed; a passage without words just
         * before a paragraph's first word goes with that paragraph.
         */
        fun paragraphStarts(tokens: List<Token>, cues: List<Cue>, starts: BooleanArray): List<Int> {
            val wordTokens = tokens.indices.filter { tokens[it].text != null }
            val out = sortedSetOf(0)
            var w = 0
            for ((i, cue) in cues.withIndex()) {
                val n = if (cue.end > cue.start) Spread.wordsOf(cue.text).size else 0
                if (n > 0 && i < starts.size && starts[i] && w < wordTokens.size) {
                    var t = wordTokens[w]
                    if (t > 0 && tokens[t - 1].text == null) t -= 1
                    out += t
                }
                w += n
            }
            return out.toList()
        }

        /** How far a project's transcription went, from its files alone (0–100). */
        fun progress(projects: Projects, p: Project): Int {
            if (p.stage == Stage.READY) return 100
            val text = Atomic.read(projects.file(p.id, "pieces.json")) ?: return 0
            val a = JSONObject(text).getJSONArray("bounds")
            val total = a.getLong(a.length() - 1).toDouble().coerceAtLeast(1.0)
            var done = 0L
            for (k in 0 until a.length() - 1) if (File(projects.dir(p.id), "pieces/%04d.json".format(k)).isFile) done += a.getLong(k + 1) - a.getLong(k)
            return (done * 100 / total).toInt()
        }
    }
}
