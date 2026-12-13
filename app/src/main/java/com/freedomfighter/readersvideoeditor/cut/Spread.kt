package com.freedomfighter.readersvideoeditor.cut

/**
 * Placing the words of a phrase on the moments the voice speaks, when only the phrase has times
 * (desktop: `words_of`, `_strength`, `_spread`, `spread_words`).
 */
object Spread {
    fun isCjk(ch: Char): Boolean {
        val cp = ch.code
        return cp in 0x3001..0x30FF || cp in 0x3400..0x4DBF || cp in 0x4E00..0x9FFF ||
            cp in 0xF900..0xFAFF || cp in 0xFF01..0xFF60
    }

    fun joinWords(words: List<String>): String {
        if (words.isEmpty()) return ""
        val sb = StringBuilder(words[0])
        for (k in 1 until words.size) {
            val prev = words[k - 1]
            val w = words[k]
            if (prev.isNotEmpty() && w.isNotEmpty() && isCjk(prev.last()) && isCjk(w[0])) sb.append(w)
            else { sb.append(' '); sb.append(w) }
        }
        return sb.toString()
    }

    private const val OPENERS = "«“([¿¡「『（【"

    private fun splitCjkChunk(chunk: String): List<String> {
        if (chunk.none(::isCjk)) return listOf(chunk)
        val trailers = (C.PUNCTUATION + C.CLOSERS.trim()).toSet()
        val out = ArrayList<String>()
        val buf = StringBuilder()
        var mode: String? = null
        for (ch in chunk) {
            when {
                ch in OPENERS -> {
                    if (buf.isNotEmpty()) { out += buf.toString(); buf.setLength(0); mode = null }
                    buf.append(ch); mode = "open"
                }
                ch in trailers -> {
                    if (buf.isNotEmpty()) buf.append(ch)
                    else if (out.isNotEmpty()) out[out.size - 1] = out.last() + ch
                    else buf.append(ch)
                }
                isCjk(ch) -> {
                    if (mode == "latin" && buf.isNotEmpty()) { out += buf.toString(); buf.setLength(0) }
                    buf.append(ch); mode = "cjk"
                    val cjkCount = buf.count { isCjk(it) && it !in OPENERS && it !in trailers }
                    if (cjkCount >= 2) { out += buf.toString(); buf.setLength(0); mode = null }
                }
                else -> {
                    if (mode == "cjk" && buf.isNotEmpty()) { out += buf.toString(); buf.setLength(0) }
                    buf.append(ch); mode = "latin"
                }
            }
        }
        if (buf.isNotEmpty()) {
            val rem = buf.toString()
            if (rem.all { it in trailers } && out.isNotEmpty()) out[out.size - 1] = out.last() + rem
            else out += rem
        }
        return out.ifEmpty { listOf(chunk) }
    }

    /** The words of a text; a punctuation mark standing alone stays with its word, and unspaced CJK breaks into short units. */
    fun wordsOf(text: String): List<String> {
        val words = ArrayList<String>()
        var opening = ""
        for (raw in Py.split(text)) {
            for (m in splitCjkChunk(raw)) {
                if (m.none { Py.isAlnum(it) || isCjk(it) }) {
                    // Joined by a no-break space, as the desktop does: the mark never starts a line alone.
                    if (m[0] in OPENERS || words.isEmpty()) opening += "$m\u00a0"
                    else words[words.size - 1] = words.last() + "\u00a0" + m
                    continue
                }
                words += opening + m
                opening = ""
            }
        }
        return words
    }

    /** 2 after the end of a sentence, 1 after another mark, 0 otherwise. */
    fun strength(word: String): Int {
        val bare = Py.rstrip(word, C.CLOSERS)
        if (bare.isNotEmpty() && bare.last() in C.SENTENCE_END) return 2
        return if (bare.isNotEmpty() && bare.last() in C.PUNCTUATION) 1 else 0
    }

    /** A word with where it was placed, in seconds. */
    data class Placed(val word: String, val start: Double, val end: Double)

    private fun spread(words: List<String>, weights: List<Int>, moments: List<DoubleArray>): List<Placed> {
        val spoken = moments.sumOf { it[1] - it[0] }
        val total = weights.sum().toDouble()
        if (spoken <= 0 || total <= 0) return emptyList()

        fun instant(position: Double, wordEnd: Boolean): Double {
            var left = position
            for ((k, m) in moments.withIndex()) {
                val length = m[1] - m[0]
                if (left < length || (wordEnd && left <= length + 1e-9) || k == moments.size - 1)
                    return m[0] + minOf(maxOf(left, 0.0), length)
                left -= length
            }
            return moments.last()[1]
        }

        val placed = ArrayList<Placed>()
        var cum = 0.0
        for (i in words.indices) {
            val d = instant(cum / total * spoken, false)
            cum += weights[i]
            val f = instant(cum / total * spoken, true)
            placed += Placed(words[i], d, maxOf(f, d))
        }
        return placed
    }

    /**
     * Each word gets a share of the spoken time by its length; the voice's pauses go to the
     * nearest punctuation marks.
     */
    fun spreadWords(words: List<String>, momentsIn: List<DoubleArray>): List<Placed> {
        val moments = momentsIn.filter { it[1] > it[0] }.map { doubleArrayOf(it[0], it[1]) }
        if (words.isEmpty() || moments.isEmpty()) return emptyList()
        val weights = words.map { it.length + 1 }
        val total = weights.sum().toDouble()
        val spoken = moments.sumOf { it[1] - it[0] }

        data class Border(val k: Int, val expected: Double, val force: Int)
        val borders = ArrayList<Border>()
        var cum = 0.0
        for (k in 1 until words.size) {
            cum += weights[k - 1]
            val force = strength(words[k - 1])
            if (force != 0) borders += Border(k, cum / total * spoken, force)
        }

        data class Pause(val length: Double, val j: Int, val cum: Double)
        val pauses = ArrayList<Pause>()
        cum = 0.0
        for (j in 0 until moments.size - 1) {
            cum += moments[j][1] - moments[j][0]
            val length = moments[j + 1][0] - moments[j][1]
            if (length >= C.PAUSE_MARK) pauses += Pause(length, j, cum)
        }
        // Python sorts the tuples (length, j, cum) in reverse: longest first, then by j, then cum.
        pauses.sortWith(compareByDescending<Pause> { it.length }.thenByDescending { it.j }.thenByDescending { it.cum })

        val tolerance = maxOf(1.0, 0.2 * spoken)
        val marks = ArrayList<Pair<Int, Int>>()   // (k, j)
        for (p in pauses) {
            var bestScore = Double.NaN
            var bestK = -1
            for (b in borders) {
                val gap = kotlin.math.abs(b.expected - p.cum)
                if (gap > tolerance || marks.any { (k2, j2) -> b.k == k2 || (b.k < k2) != (p.j < j2) }) continue
                val score = gap + (if (b.force == 2) 0.0 else 0.6)
                if (bestK < 0 || score < bestScore) { bestScore = score; bestK = b.k }
            }
            if (bestK >= 0) marks += bestK to p.j
        }
        marks.sortWith(compareBy<Pair<Int, Int>> { it.first }.thenBy { it.second })

        val placed = ArrayList<Placed>()
        var k0 = 0
        var j0 = 0
        for ((k, j) in marks + (words.size to moments.size - 1)) {
            placed += spread(words.subList(k0, k), weights.subList(k0, k), moments.subList(j0, j + 1))
            k0 = k; j0 = j + 1
        }
        return placed
    }
}
