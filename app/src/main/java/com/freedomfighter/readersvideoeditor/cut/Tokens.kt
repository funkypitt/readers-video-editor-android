package com.freedomfighter.readersvideoeditor.cut

/**
 * A token of the page: a word with its times, or a passage without words ([text] null) long
 * enough to be marked like a word. [sentence] numbers the sentence (−1 for a passage).
 */
data class Token(val text: String?, val start: Double, val end: Double, val sentence: Int)

/** A word as the transcription gives it, before it becomes a token: its times may still move. */
class Word(var text: String, var start: Double, var end: Double, val sentence: Int)

/** A phrase with its times and nothing finer: a subtitle cue, or a segment whisper heard. */
data class Cue(val start: Double, val end: Double, val text: String)

object Tokens {
    /** Words → tokens, with the passages "without words" (desktop: `tokens_from_words`). */
    fun fromWords(words: List<Word>, duration: Double): List<Token> {
        var prev = 0.0
        for (w in words) { w.start = maxOf(w.start, prev); prev = w.start }
        for ((i, w) in words.withIndex()) {
            w.end = maxOf(w.end, w.start + 0.01)
            if (i + 1 < words.size && w.end > words[i + 1].start) w.end = maxOf(w.start, words[i + 1].start)
        }
        if (duration > 0) for (w in words) { w.start = minOf(w.start, duration); w.end = minOf(w.end, duration) }
        val tokens = ArrayList<Token>()
        var cursor = 0.0
        for (w in words) {
            if (w.start - cursor >= C.PAUSE_GAP) tokens += Token(null, Py.round3(cursor), Py.round3(w.start), -1)
            tokens += Token(w.text, Py.round3(w.start), Py.round3(w.end), w.sentence)
            cursor = w.end
        }
        if (duration - cursor >= C.PAUSE_GAP) tokens += Token(null, Py.round3(cursor), Py.round3(duration), -1)
        return placeEdges(tokens, duration)
    }

    /** A passage at the very start or end of the file from [C.EDGE_GAP] on (desktop: `place_edges`). */
    fun placeEdges(tokens: List<Token>, duration: Double): List<Token> {
        var t = tokens
        if (t.isNotEmpty() && t[0].text != null && t[0].start >= C.EDGE_GAP) t = listOf(Token(null, 0.0, t[0].start, -1)) + t
        if (t.isNotEmpty() && t.last().text != null && duration - t.last().end >= C.EDGE_GAP)
            t = t + Token(null, t.last().end, Py.round3(duration), -1)
        return t
    }

    /**
     * Phrases → tokens: the words of each phrase spread over the moments the voice speaks inside
     * it, measured in the sound, the ends of sentences on its pauses (desktop: `tokens_from_srt`).
     */
    fun fromCues(cues: List<Cue>, sound: Sound, duration: Double): List<Token> {
        val sr = sound.rate
        val words = ArrayList<Word>()
        var sentence = 0
        for (cue in cues) {
            val a = maxOf(0L, (cue.start * sr).toLong())
            val b = minOf(sound.frames, (cue.end * sr).toLong())
            val moments = if (b - a > sr / 10) {
                Speech.moments(sound.read(a, (b - a).toInt()), sr).map { doubleArrayOf(cue.start + it[0], cue.start + it[1]) }
            } else listOf(doubleArrayOf(cue.start, cue.end))
            for (p in Spread.spreadWords(Spread.wordsOf(cue.text), moments)) {
                words += Word(p.word, p.start, p.end, sentence)
                if (Spread.strength(p.word) == 2) sentence++
            }
            sentence++
        }
        return fromWords(words, duration)
    }

    /**
     * A word that lasts too long (whisper stretched it over a pause or some music) brought back to
     * a plausible length on the side of its reliable neighbour (desktop: `repair_word_timings`).
     * Words are grouped by [Word.sentence], which holds the segment's number at this stage.
     */
    fun repairWordTimings(words: List<Word>): List<Word> {
        val bySeg = LinkedHashMap<Int, MutableList<Word>>()
        for (w in words) bySeg.getOrPut(w.sentence) { ArrayList() } += w
        for (ws in bySeg.values) {
            if (ws.size < 2) continue
            val durs = ws.map { it.end - it.start }.sorted()
            val limit = maxOf(C.WORD_MAX_DUR, C.WORD_RATIO * durs[durs.size / 2])
            for ((i, w) in ws.withIndex()) {
                if (w.end - w.start <= limit) continue
                val est = maxOf(0.25, w.text.length / C.WORD_CPS)
                val prevGap = if (i > 0) w.start - ws[i - 1].end else 999.0
                val nextGap = if (i + 1 < ws.size) ws[i + 1].start - w.end else 999.0
                when {
                    nextGap < 2.0 -> w.start = maxOf(w.end - est, if (i > 0) ws[i - 1].end else 0.0)
                    prevGap < 2.0 -> w.end = minOf(w.start + est, if (i + 1 < ws.size) ws[i + 1].start else w.end)
                    else -> w.end = w.start + est
                }
            }
        }
        return words
    }
}
