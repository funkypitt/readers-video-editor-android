package com.freedomfighter.readersvideoeditor.cut

import kotlin.math.sqrt

/** Where a voice alone speaks, between its pauses (desktop: `speech_moments`). */
object Speech {
    /** [x] at [sr] Hz → [start, end] pairs in seconds, relative to the start of [x]. */
    fun moments(x: DoubleArray, sr: Int): List<DoubleArray> {
        val total = x.size / sr.toDouble()
        val step = maxOf(1, (sr * 0.010).toInt())
        val n = x.size / step
        if (n < 5) return listOf(doubleArrayOf(0.0, total))
        val e = DoubleArray(n) { i ->
            var s = 0.0
            val base = i * step
            for (k in 0 until step) { val v = x[base + k]; s += v * v }
            sqrt(s / step)
        }
        val loud = Py.percentile(e, 95.0)
        if (loud <= 1e-5) return listOf(doubleArrayOf(0.0, total))
        val limit = maxOf(loud * 0.03, 1e-4)
        val moments = ArrayList<DoubleArray>()
        var start = -1
        for (i in 0..n) {
            val on = i < n && e[i] > limit
            if (on && start < 0) {
                start = i
            } else if (!on && start >= 0) {
                val a = start * step / sr.toDouble()
                val b = i * step / sr.toDouble()
                if (moments.isNotEmpty() && a - moments.last()[1] < C.PAUSE_SPEECH) moments.last()[1] = b
                else if (b - a >= 0.03 || moments.isEmpty()) moments += doubleArrayOf(a, b)
                start = -1
            }
        }
        return moments.ifEmpty { listOf(doubleArrayOf(0.0, total)) }
    }
}
