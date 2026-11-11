package com.freedomfighter.readersvideoeditor.cut

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * A rate change for a stream of samples fed piece by piece: the same filter as readers-speech's
 * `Resample` (windowed sinc low-pass at the lower Nyquist, ×0.92, 16 taps a side, Hann window,
 * weights normalised), but with the weights worked out once per phase instead of a sine and a
 * cosine per tap and per sample, and carried across pieces so that a piece's edges are filtered
 * like its middle. An hour of 48 kHz sound becomes 16 kHz in a fraction of the time.
 *
 * [push] hands over input and returns what output it allows; [finish] returns the rest.
 */
class Resampler(private val inRate: Int, private val outRate: Int) {
    private val taps = 16
    private val up: Int
    private val down: Int
    /** Weights by phase: [phase][0 until 2·taps+1], for input offsets −taps+1 … taps+1 around the floor of the centre. */
    private val table: Array<DoubleArray>?
    private val cutoff = minOf(inRate, outRate) / 2.0 * 0.92 / inRate

    init {
        val g = gcd(inRate, outRate)
        up = outRate / g
        down = inRate / g
        table = if (up <= 2048) Array(up) { p -> weights(p.toDouble() / up) } else null
    }

    private var buf = FloatArray(0)          // input not yet entirely used, from absolute index [bufStart]
    private var bufStart = 0L
    private var produced = 0L                // output samples handed out so far
    private var consumed = 0L                // input samples received so far

    private fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)

    /** The normalised weights for a centre at fraction [frac] past an input sample. */
    private fun weights(frac: Double): DoubleArray {
        val w = DoubleArray(2 * taps + 1)
        var sum = 0.0
        for (j in 0 until 2 * taps + 1) {
            val d = (j - taps) - frac
            val s = if (d == 0.0) 2 * cutoff else sin(2 * PI * cutoff * d) / (PI * d)
            val hann = 0.5 + 0.5 * cos(PI * d / (taps + 1))
            w[j] = s * hann; sum += w[j]
        }
        for (j in w.indices) w[j] /= sum
        return w
    }

    /** The output sample [i]: its centre is at input i·down/up. Reads [buf]; samples beyond the ends count as absent. */
    private fun sample(i: Long, end: Long): Float {
        val num = i * down
        val base = num / up
        val phase = (num % up).toInt()
        val w = table?.get(phase) ?: weights(phase.toDouble() / up)
        var acc = 0.0
        var wsum = 0.0
        for (j in 0 until 2 * taps + 1) {
            val k = base + j - taps
            if (k < 0 || k >= end) continue
            acc += buf[(k - bufStart).toInt()] * w[j]; wsum += w[j]
        }
        return if (wsum == 0.0) 0f else (acc / wsum).toFloat()
    }

    /** Takes [x] (the next input samples) and returns the output samples it makes possible. */
    fun push(x: FloatArray): FloatArray {
        if (inRate == outRate) { consumed += x.size; produced += x.size; return x }
        buf = buf + x
        consumed += x.size
        return drain(final = false)
    }

    /** The output still owed once the input has ended. */
    fun finish(): FloatArray = if (inRate == outRate) FloatArray(0) else drain(final = true)

    private fun drain(final: Boolean): FloatArray {
        val total = if (final) consumed * up / down else Long.MAX_VALUE
        val out = FloatList()
        while (true) {
            if (produced >= total) break
            val base = produced * down / up
            // the window reaches taps samples past the floor of the centre: wait for them, unless the input has ended
            if (!final && base + taps >= consumed) break
            out.add(sample(produced, consumed))
            produced++
        }
        // keep only what the next output still needs: from taps samples before its centre
        val keepFrom = maxOf(bufStart, produced * down / up - taps)
        if (keepFrom > bufStart) {
            buf = buf.copyOfRange((keepFrom - bufStart).toInt(), buf.size)
            bufStart = keepFrom
        }
        return out.toArray()
    }

    private class FloatList {
        private var a = FloatArray(1 shl 16); var size = 0; private set
        fun add(v: Float) { if (size == a.size) a = a.copyOf(a.size * 2); a[size++] = v }
        fun toArray(): FloatArray = a.copyOf(size)
    }
}
