package com.freedomfighter.readersvideoeditor.cut

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * A piece kept in the edit, in seconds of the source: [d] to [f], its sound faded in over [fi]
 * and out over [fo]; [vi] / [vo] say whether the picture fades from / to black there; [range]
 * is the tokens [first, last] it holds.
 */
data class Cut(val d: Double, val f: Double, val fi: Double, val fo: Double, val vi: Boolean, val vo: Boolean, val range: IntRange)

/** Highlighted tokens → the pieces of the edit (desktop: `margins` … `compute_cuts`). */
object Cuts {
    /** How far before and after the words a cut is aimed, and how far it may look for quiet. */
    fun margins(fade: Double): Triple<Double, Double, Double> {
        val before = minOf(maxOf(fade * 0.6, 0.15), 0.5)
        val after = minOf(maxOf(fade * 0.8, 0.25), 0.6)
        return Triple(before, after, maxOf(before, after) + 0.25)
    }

    /** The quietest instant of [a, b] nearest to [aimIn] (desktop: `quiet_point`). */
    fun quietPoint(sound: Sound?, a: Double, b: Double, aimIn: Double): Double {
        val aim = minOf(maxOf(aimIn, a), b)
        if (b - a < 0.03 || sound == null) return aim
        val sr = sound.rate
        val step = maxOf(1, (sr * 0.010).toInt())
        val start = maxOf(0L, ((a - 0.015) * sr).toLong())
        val end = minOf(sound.frames, ((b + 0.015) * sr).toLong())
        if (end - start < step * 3) return aim
        val x = sound.read(start, (end - start).toInt())
        val n = x.size / step
        if (n < 3) return aim
        val raw = DoubleArray(n) { i ->
            var s = 0.0
            val base = i * step
            for (k in 0 until step) { val v = x[base + k]; s += v * v }
            sqrt(s / step + 1e-12)
        }
        // numpy.convolve(e, ones(3) / 3, mode="same"): the zero-padded mean of three.
        val third = 1.0 / 3.0
        val e = DoubleArray(n) { i ->
            val l = if (i > 0) raw[i - 1] else 0.0
            val r = if (i + 1 < n) raw[i + 1] else 0.0
            l * third + raw[i] * third + r * third
        }
        val t = DoubleArray(n) { (start + (it + 0.5) * step) / sr }
        var min = Double.POSITIVE_INFINITY
        var any = false
        for (i in 0 until n) if (t[i] >= a && t[i] <= b) { any = true; if (e[i] < min) min = e[i] }
        if (!any) return aim
        val threshold = maxOf(min * 2.0, 1e-4)
        var best = Double.NaN
        var bestGap = Double.POSITIVE_INFINITY
        for (i in 0 until n) {
            if (t[i] < a || t[i] > b || e[i] > threshold) continue
            val gap = abs(t[i] - aim)
            if (gap < bestGap) { bestGap = gap; best = t[i] }
        }
        return if (best.isNaN()) aim else best
    }

    /** Ranges of token indices, in order, clipped to [0, n) and merged when they touch. */
    fun cleanRanges(ranges: List<IntRange>, n: Int): List<IntRange> {
        val raw = ArrayList<IntRange>()
        for (p in ranges) {
            val i = maxOf(0, minOf(p.first, p.last))
            val j = minOf(n - 1, maxOf(p.first, p.last))
            if (i <= j) raw += i..j
        }
        raw.sortWith(compareBy<IntRange> { it.first }.thenBy { it.last })
        val clean = ArrayList<IntRange>()
        for (r in raw) {
            if (clean.isNotEmpty() && r.first <= clean.last().last + 1) clean[clean.size - 1] = clean.last().first..maxOf(r.last, clean.last().last)
            else clean += r
        }
        return clean
    }

    /** What the ranges leave out, among n tokens. */
    fun complement(clean: List<IntRange>, n: Int): List<IntRange> {
        val rest = ArrayList<IntRange>()
        var start = 0
        for (r in clean) {
            if (r.first > start) rest += start..(r.first - 1)
            start = r.last + 1
        }
        if (start < n) rest += start..(n - 1)
        return rest
    }

    /**
     * Ranges of tokens → pieces kept. [inverse]: the ranges are what is cut. [estimated]: the
     * words' times were spread over phrases rather than heard one by one, so each edge is looked
     * for on both sides of where it is thought to be.
     */
    fun compute(
        sound: Sound?, tokens: List<Token>, ranges: List<IntRange>, fade: Double, duration: Double,
        inverse: Boolean = false, estimated: Boolean = false, reach: Double = C.ESTIMATED_PLAY,
    ): List<Cut> {
        val n = tokens.size
        var clean = cleanRanges(ranges, n)
        if (inverse) clean = complement(clean, n)
        if (clean.isEmpty()) return emptyList()
        val endMedia = if (duration > 0) duration else tokens.last().end
        val (aimBefore, aimAfter, reachOut) = margins(fade)
        val overrun = if (inverse) 0.0 else 0.04
        val play = if (estimated) reach else 0.0

        class M(var d: Double, var f: Double, val fi: Double, val fo: Double, val range: IntRange)
        val cuts = ArrayList<M>()
        for (r in clean) {
            val i = r.first
            val j = r.last
            val dRaw = tokens[i].start
            val fRaw = tokens[j].end
            var k = i - 1
            while (k >= 0 && tokens[k].text == null) k--
            val prevEnd = if (k >= 0) tokens[k].end else 0.0
            k = j + 1
            while (k < n && tokens[k].text == null) k++
            val nextStart = if (k < n) tokens[k].start else endMedia
            val a = maxOf(0.0, prevEnd - overrun - play, dRaw - reachOut)
            var d = quietPoint(sound, minOf(a, dRaw), minOf(dRaw + play, fRaw), dRaw - aimBefore)
            val b = minOf(endMedia, nextStart + overrun + play, fRaw + reachOut)
            var f = quietPoint(sound, maxOf(fRaw - play, d), maxOf(b, fRaw), fRaw + aimAfter)
            if (inverse && i == 0) d = 0.0
            if (inverse && j == n - 1) f = endMedia
            if (cuts.isNotEmpty() && d < cuts.last().f) {
                val last = cuts.last()
                var middle = (tokens[last.range.last + 1].start + tokens[i - 1].end) / 2.0
                middle = minOf(maxOf(middle, last.d + 0.05), f)
                last.f = middle
                d = middle
            }
            if (f - d < 0.05) continue
            val fi: Double
            val fo: Double
            if (fade > 0) {
                fi = minOf(maxOf(dRaw - d, 0.03), fade)
                fo = minOf(maxOf(f - fRaw, 0.03), fade)
            } else {
                fi = C.ANTI_CLICK; fo = C.ANTI_CLICK
            }
            cuts += M(d, f, fi, fo, i..j)
        }
        return cuts.mapIndexed { idx, c ->
            // no fade from black at the very start: the first frame is the thumbnail the social networks show
            val vi = idx > 0 && c.d - cuts[idx - 1].f >= C.IMAGE_FADE_MIN
            val vo = idx == cuts.size - 1 || cuts[idx + 1].d - c.f >= C.IMAGE_FADE_MIN
            val half = (c.f - c.d) / 2.0
            Cut(
                Py.round3(c.d), Py.round3(c.f),
                Py.round3(minOf(c.fi, half)), Py.round3(minOf(c.fo, half)),
                vi, vo, c.range,
            )
        }
    }

    /** The length of the edit, in seconds. */
    fun length(cuts: List<Cut>): Double = cuts.sumOf { it.f - it.d }
}
