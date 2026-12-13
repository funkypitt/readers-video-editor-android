package com.freedomfighter.readersvideoeditor.cut

import kotlin.math.pow
import kotlin.math.sqrt

/** Where a voice alone speaks, between its pauses (desktop: `voice_threshold`, `speech_moments`). */
object Speech {
    /**
     * The level above which a recording speaks, measured across the whole [sound] in 10 ms frames
     * without ever holding the whole waveform in memory: 12 dB above its 10th-percentile room floor,
     * clamped between 3 % and 25 % of its 95th-percentile loud passages.
     */
    fun voiceThreshold(sound: Sound): Double? {
        val sr = sound.rate
        val step = maxOf(1, (sr * 0.010).toInt())
        val n = (sound.frames / step).toInt()
        if (n < 5) return null
        val raw = DoubleArray(n)
        val batchFrames = 2000
        var done = 0
        while (done < n) {
            val take = minOf(batchFrames, n - done)
            val x = sound.read(done.toLong() * step, take * step)
            val got = minOf(take, x.size / step)
            for (j in 0 until got) {
                var s = 0.0
                val base = j * step
                for (k in 0 until step) { val v = x[base + k]; s += v * v }
                raw[done + j] = sqrt(s / step)
            }
            if (got <= 0) break
            done += got
        }
        val valid = DoubleArray(done) { raw[it] }.filter { it > 1e-5 }.toDoubleArray()
        if (valid.size < 5) return null
        val loud = Py.percentile(valid, 95.0)
        val room = Py.percentile(valid, 10.0)
        return minOf(maxOf(loud * 0.03, room * 10.0.pow(C.VOICE_OVER_ROOM_DB / 20.0), 1e-4), maxOf(loud * 0.25, 1e-4))
    }

    fun voiceThreshold(x: DoubleArray, sr: Int): Double? = voiceThreshold(ArraySound(x, sr))

    /** [x] at [sr] Hz → [start, end] pairs in seconds, relative to the start of [x]. */
    fun moments(x: DoubleArray, sr: Int, threshold: Double? = null): List<DoubleArray> {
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
        val limit = if (threshold != null && threshold != 0.0) threshold else maxOf(loud * 0.03, 1e-4)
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
