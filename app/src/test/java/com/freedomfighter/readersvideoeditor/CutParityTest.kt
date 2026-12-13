package com.freedomfighter.readersvideoeditor

import com.freedomfighter.readersvideoeditor.cut.ArraySound
import com.freedomfighter.readersvideoeditor.cut.C
import com.freedomfighter.readersvideoeditor.cut.Cue
import com.freedomfighter.readersvideoeditor.cut.Cuts
import com.freedomfighter.readersvideoeditor.cut.Pieces
import com.freedomfighter.readersvideoeditor.cut.Speech
import com.freedomfighter.readersvideoeditor.cut.Spread
import com.freedomfighter.readersvideoeditor.cut.Token
import com.freedomfighter.readersvideoeditor.cut.Tokens
import com.freedomfighter.readersvideoeditor.cut.Word
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * The Kotlin cutting method against the desktop's own numbers (tools/golden.py writes them by
 * running readers_video_editor.py). Times must agree to the millisecond.
 */
class CutParityTest {
    private val ms = 0.0015   // a millisecond, and the half of one that rounding may leave

    private fun res(name: String): String =
        javaClass.classLoader!!.getResourceAsStream("golden/$name")!!.readBytes().toString(Charsets.UTF_8)

    private val voice: DoubleArray by lazy {
        val bytes = javaClass.classLoader!!.getResourceAsStream("golden/voice.pcm")!!.readBytes()
        val sb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        DoubleArray(bytes.size / 2) { sb.get(it) / 32768.0 }
    }
    private val rate = 16_000
    private val meta by lazy { JSONObject(res("meta.json")) }
    private val duration get() = meta.getDouble("duration")

    private fun near(what: String, expected: Double, actual: Double) {
        if (abs(expected - actual) > ms) fail("$what: desktop $expected, here $actual")
    }

    private fun tokens(a: JSONArray): List<Token> = (0 until a.length()).map {
        val t = a.getJSONArray(it)
        Token(if (t.isNull(0)) null else t.getString(0), t.getDouble(1), t.getDouble(2), t.getInt(3))
    }

    private fun sameTokens(what: String, expected: List<Token>, actual: List<Token>) {
        assertEquals("$what: number of tokens", expected.size, actual.size)
        for (i in expected.indices) {
            assertEquals("$what #$i text", expected[i].text, actual[i].text)
            near("$what #$i start", expected[i].start, actual[i].start)
            near("$what #$i end", expected[i].end, actual[i].end)
            assertEquals("$what #$i sentence", expected[i].sentence, actual[i].sentence)
        }
    }

    private fun strings(a: JSONArray) = (0 until a.length()).map { a.getString(it) }
    private fun pairs(a: JSONArray) = (0 until a.length()).map { val p = a.getJSONArray(it); doubleArrayOf(p.getDouble(0), p.getDouble(1)) }
    private fun ranges(a: JSONArray) = (0 until a.length()).map { val p = a.getJSONArray(it); p.getInt(0)..p.getInt(1) }

    @Test fun voiceThreshold() {
        val cases = JSONArray(res("voice_threshold.json"))
        for (c in 0 until cases.length()) {
            val case = cases.getJSONObject(c)
            val x = voice.copyOfRange(case.getInt("a"), case.getInt("b"))
            val actual = Speech.voiceThreshold(x, rate)
            if (case.isNull("out")) assertEquals("case $c", null, actual)
            else near("case $c", case.getDouble("out"), actual!!)
        }
    }

    @Test fun speechMoments() {
        val cases = JSONArray(res("speech_moments.json"))
        for (c in 0 until cases.length()) {
            val case = cases.getJSONObject(c)
            val x = voice.copyOfRange(case.getInt("a"), case.getInt("b"))
            val threshold = if (case.has("threshold") && !case.isNull("threshold")) case.getDouble("threshold") else null
            val expected = pairs(case.getJSONArray("out"))
            val actual = Speech.moments(x, rate, threshold)
            assertEquals("case $c: moments", expected.size, actual.size)
            for (i in expected.indices) {
                near("case $c moment $i start", expected[i][0], actual[i][0])
                near("case $c moment $i end", expected[i][1], actual[i][1])
            }
        }
    }

    @Test fun wordsOf() {
        val cases = JSONArray(res("words_of.json"))
        for (c in 0 until cases.length()) {
            val case = cases.getJSONObject(c)
            val words = Spread.wordsOf(case.getString("text"))
            assertEquals("case $c", strings(case.getJSONArray("out")), words)
            val strength = case.getJSONArray("strength")
            assertEquals("case $c strength", (0 until strength.length()).map { strength.getInt(it) }, words.map { Spread.strength(it) })
        }
    }

    @Test fun spreadWords() {
        val cases = JSONArray(res("spread_words.json"))
        for (c in 0 until cases.length()) {
            val case = cases.getJSONObject(c)
            val out = case.getJSONArray("out")
            val actual = Spread.spreadWords(strings(case.getJSONArray("words")), pairs(case.getJSONArray("moments")))
            assertEquals("case $c: words placed", out.length(), actual.size)
            for (i in actual.indices) {
                val e = out.getJSONArray(i)
                assertEquals("case $c #$i", e.getString(0), actual[i].word)
                near("case $c #$i start", e.getDouble(1), actual[i].start)
                near("case $c #$i end", e.getDouble(2), actual[i].end)
            }
        }
    }

    @Test fun tokensFromSrt() {
        val cases = JSONArray(res("tokens_from_srt.json"))
        val sound = ArraySound(voice, rate)
        for (c in 0 until cases.length()) {
            val case = cases.getJSONObject(c)
            val cuesJ = case.getJSONArray("cues")
            val cues = (0 until cuesJ.length()).map { val q = cuesJ.getJSONArray(it); Cue(q.getDouble(0), q.getDouble(1), q.getString(2)) }
            sameTokens("case $c", tokens(case.getJSONArray("out")), Tokens.fromCues(cues, sound, case.getDouble("duration")))
        }
    }

    private fun words(a: JSONArray) = (0 until a.length()).map {
        val w = a.getJSONArray(it); Word(w.getString(0), w.getDouble(1), w.getDouble(2), w.getInt(3))
    }

    @Test fun tokensFromWords() {
        val cases = JSONArray(res("tokens_from_words.json"))
        for (c in 0 until cases.length()) {
            val case = cases.getJSONObject(c)
            sameTokens("case $c", tokens(case.getJSONArray("out")), Tokens.fromWords(words(case.getJSONArray("words")), case.getDouble("duration")))
        }
    }

    @Test fun repairWordTimings() {
        val cases = JSONArray(res("repair_word_timings.json"))
        for (c in 0 until cases.length()) {
            val case = cases.getJSONObject(c)
            val actual = Tokens.repairWordTimings(words(case.getJSONArray("words")))
            val expected = words(case.getJSONArray("out"))
            assertEquals(expected.size, actual.size)
            for (i in expected.indices) {
                near("case $c #$i start", expected[i].start, actual[i].start)
                near("case $c #$i end", expected[i].end, actual[i].end)
            }
        }
    }

    @Test fun pieceBounds() {
        val n = 20 * 60 * rate
        val long = DoubleArray(n) { voice[it % voice.size] }
        val cases = JSONArray(res("piece_bounds.json"))
        for (c in 0 until cases.length()) {
            val case = cases.getJSONObject(c)
            val frames = if (case.has("frames")) case.getInt("frames") else n
            val actual = Pieces.bounds(ArraySound(long.copyOf(frames), rate), case.getDouble("piece"), case.getDouble("search"))
            val out = case.getJSONArray("out")
            assertEquals("case $c", (0 until out.length()).map { out.getLong(it) }, actual)
        }
    }

    @Test fun quietPoint() {
        val cases = JSONArray(res("quiet_point.json"))
        val sound = ArraySound(voice, rate)
        for (c in 0 until cases.length()) {
            val case = cases.getJSONObject(c)
            near("case $c", case.getDouble("out"), Cuts.quietPoint(sound, case.getDouble("a"), case.getDouble("b"), case.getDouble("aim")))
        }
    }

    @Test fun cutPoint() {
        val cases = JSONArray(res("cut_point.json"))
        val sound = ArraySound(voice, rate)
        for (c in 0 until cases.length()) {
            val case = cases.getJSONObject(c)
            val kept = if (case.isNull("kept")) null else {
                val k = case.getJSONArray("kept"); k.getDouble(0) to k.getDouble(1)
            }
            near("case $c", case.getDouble("out"),
                Cuts.cutPoint(sound, case.getDouble("lo"), case.getDouble("hi"), case.getDouble("aim"), kept))
        }
    }

    @Test fun readSrt() {
        val raw = "\uFEFF1\r\n00:00:01,200 --> 00:00:03,450\r\n<i>Bonjour</i> à tous !\r\n\r\n2\n00:05.50 --> 00:07.000 align:start\n{\\an8}Suite <5 km\n"
        val cues = Tokens.readSrt(raw)
        assertEquals(2, cues.size)
        near("cue 0 start", 1.2, cues[0].start)
        near("cue 0 end", 3.45, cues[0].end)
        assertEquals("Bonjour à tous !", cues[0].text)
        near("cue 1 start", 5.5, cues[1].start)
        near("cue 1 end", 7.0, cues[1].end)
        assertEquals("Suite <5 km", cues[1].text)
    }

    @Test fun cleanRangesAndComplement() {
        val cases = JSONArray(res("clean_ranges.json"))
        for (c in 0 until cases.length()) {
            val case = cases.getJSONObject(c)
            val n = case.getInt("n")
            val clean = Cuts.cleanRanges(ranges(case.getJSONArray("ranges")), n)
            assertEquals("case $c clean", ranges(case.getJSONArray("clean")), clean)
            assertEquals("case $c complement", ranges(case.getJSONArray("complement")), Cuts.complement(clean, n))
        }
    }

    @Test fun computeCuts() {
        val all = JSONObject(res("compute_cuts.json"))
        val sets = all.getJSONObject("tokens")
        val sound = ArraySound(voice, rate)
        val cases = all.getJSONArray("cases")
        for (c in 0 until cases.length()) {
            val case = cases.getJSONObject(c)
            val toks = tokens(sets.getJSONArray(case.getString("tokens")))
            val pfade = case.optDouble("passage_fade", 0.0)
            val struckRanges = if (case.has("struck")) ranges(case.getJSONArray("struck")) else emptyList()
            val removed = if (struckRanges.isEmpty()) null else BooleanArray(toks.size) { idx -> struckRanges.any { idx in it } }
            val what = "case $c (${case.getString("tokens")}, ${case.getJSONArray("ranges")}, fade ${case.getDouble("fade")}, pfade $pfade, inverse ${case.getBoolean("inverse")})"
            val actual = Cuts.compute(
                sound, toks, ranges(case.getJSONArray("ranges")),
                case.getDouble("fade"), duration, case.getBoolean("inverse"), case.getBoolean("estimated"),
                removed = removed, passageFade = pfade,
                reach = C.DESKTOP_ESTIMATED_PLAY,   // the desktop's value: the phone's differs on purpose (docs/NOTES.md)
            )
            val out = case.getJSONArray("out")
            assertEquals("$what: pieces", out.length(), actual.size)
            for (i in actual.indices) {
                val e = out.getJSONObject(i)
                near("$what #$i d", e.getDouble("d"), actual[i].d)
                near("$what #$i f", e.getDouble("f"), actual[i].f)
                near("$what #$i fi", e.getDouble("fi"), actual[i].fi)
                near("$what #$i fo", e.getDouble("fo"), actual[i].fo)
                assertEquals("$what #$i vi", e.getBoolean("vi"), actual[i].vi)
                assertEquals("$what #$i vo", e.getBoolean("vo"), actual[i].vo)
                if (e.has("passage")) assertEquals("$what #$i passage", e.getBoolean("passage"), actual[i].passage)
                val r = e.getJSONArray("range")
                assertEquals("$what #$i range", r.getInt(0)..r.getInt(1), actual[i].range)
            }
        }
    }
}
