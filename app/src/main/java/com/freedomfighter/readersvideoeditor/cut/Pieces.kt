package com.freedomfighter.readersvideoeditor.cut

/**
 * Where a long sound is cut into pieces for whisper (desktop: `piece_bounds`): about every
 * [piece] seconds, at the quietest half second found within [search] seconds of the round mark,
 * so that no word is split. A sound shorter than a piece and a half stays whole. Read by windows:
 * the sound is never held whole.
 */
object Pieces {
    const val PIECE = 300.0
    const val SEARCH = 20.0

    fun bounds(sound: Sound, piece: Double = PIECE, search: Double = SEARCH): List<Long> {
        val sr = sound.rate
        val n = sound.frames
        val step = (piece * sr).toLong()
        val hop = (0.1 * sr).toInt()
        val bounds = arrayListOf(0L)
        while (n - bounds.last() > step * 1.5) {
            val target = bounds.last() + step
            val a = target - (search * sr).toLong()
            val seg = sound.read(a, (target + (search * sr).toLong() - a).toInt())
            val frames = seg.size / hop
            val rms = DoubleArray(frames) { i ->
                var s = 0.0
                val base = i * hop
                for (k in 0 until hop) { val v = seg[base + k]; s += v * v }
                s / hop
            }
            // numpy.convolve(rms, ones(5) / 5, mode="valid"), then its first smallest value.
            val fifth = 1.0 / 5.0
            var best = 0
            var bestValue = Double.POSITIVE_INFINITY
            for (i in 0..frames - 5) {
                val q = rms[i] * fifth + rms[i + 1] * fifth + rms[i + 2] * fifth + rms[i + 3] * fifth + rms[i + 4] * fifth
                if (q < bestValue) { bestValue = q; best = i }
            }
            bounds += a + best.toLong() * hop + hop * 5 / 2
        }
        bounds += n
        return bounds
    }
}
