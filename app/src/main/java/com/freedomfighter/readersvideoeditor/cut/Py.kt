package com.freedomfighter.readersvideoeditor.cut

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * The few places where Python and NumPy behave differently from the obvious Kotlin, written out
 * so that the port gives the desktop's numbers to the millisecond (tests: CutParityTest).
 */
internal object Py {
    /**
     * Python's `round(x, 3)`: the exact binary value rounded to three decimals, ties to even —
     * not `Math.round(x * 1000) / 1000.0`, which drifts by a millisecond on some values.
     */
    fun round3(x: Double): Double =
        if (x.isNaN() || x.isInfinite()) x else BigDecimal(x).setScale(3, RoundingMode.HALF_EVEN).toDouble()

    /** Python's `str.isspace` for one character (NBSP and the narrow spaces included). */
    fun isSpace(c: Char): Boolean =
        Character.isWhitespace(c) || Character.isSpaceChar(c) || c == '\u0085'

    /** Python's `str.split()` with no argument. */
    fun split(text: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        for (c in text) {
            if (isSpace(c)) { if (sb.isNotEmpty()) { out += sb.toString(); sb.setLength(0) } }
            else sb.append(c)
        }
        if (sb.isNotEmpty()) out += sb.toString()
        return out
    }

    /** Python's `str.isalnum` for one character: letters, and every kind of number. */
    fun isAlnum(c: Char): Boolean {
        if (Character.isLetterOrDigit(c)) return true
        val t = Character.getType(c)
        return t == Character.OTHER_NUMBER.toInt() || t == Character.LETTER_NUMBER.toInt()
    }

    /** Python's `str.rstrip(chars)`. */
    fun rstrip(s: String, chars: String): String {
        var end = s.length
        while (end > 0 && s[end - 1] in chars) end--
        return s.substring(0, end)
    }

    /**
     * `numpy.percentile(v, q)` with NumPy 1.26's default ("linear") method, in its own order of
     * operations: the virtual index n·q + (1 − q) − 1, then its lerp, which counts from the
     * upper neighbour when the fraction is one half or more.
     */
    fun percentile(values: DoubleArray, q: Double): Double {
        val v = values.sortedArray()
        val n = v.size
        if (n == 0) return Double.NaN
        val quantile = q / 100.0
        val index = (n * quantile + (1.0 + quantile * (1.0 - 1.0 - 1.0)) - 1.0).coerceIn(0.0, (n - 1).toDouble())
        val lo = kotlin.math.floor(index).toInt()
        val hi = minOf(lo + 1, n - 1)
        val t = index - lo
        val a = v[lo]
        val b = v[hi]
        val diff = b - a
        return if (t >= 0.5) b - diff * (1 - t) else a + diff * t
    }
}
