package com.freedomfighter.readersvideoeditor.cut

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * A piece kept in the edit, in seconds of the source: [d] to [f], its sound faded in over [fi]
 * and out over [fo]; [vi] / [vo] say whether the picture fades from / to black there; [range]
 * is the tokens [first, last] it holds; [passage] is true when unhighlighted text lies before it.
 */
data class Cut(
    val d: Double, val f: Double, val fi: Double, val fo: Double,
    val vi: Boolean, val vo: Boolean, val range: IntRange, val passage: Boolean = false,
)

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

    /** (times, dB) of [sound] between [a] and [b] in frames of [step], smoothed over three frames (desktop: `_levels`). */
    fun levels(sound: Sound, a: Double, b: Double, step: Double = 0.01): Pair<DoubleArray, DoubleArray>? {
        val sr = sound.rate
        val hop = maxOf(1, (sr * step).toInt())
        val start = maxOf(0L, (a * sr).toLong())
        val end = minOf(sound.frames, (b * sr).toLong())
        if (end - start < hop * 3L) return null
        val x = sound.read(start, (end - start).toInt())
        val n = x.size / hop
        if (n < 3) return null
        val raw = DoubleArray(n) { i ->
            var s = 0.0
            val base = i * hop
            for (k in 0 until hop) { val v = x[base + k]; s += v * v }
            s / hop
        }
        val third = 1.0 / 3.0
        val db = DoubleArray(n) { i ->
            val l = if (i > 0) raw[i - 1] else 0.0
            val r = if (i + 1 < n) raw[i + 1] else 0.0
            val e = l * third + raw[i] * third + r * third
            10.0 * log10(e + 1e-12)
        }
        val t = DoubleArray(n) { (start + (it + 0.5) * hop) / sr }
        return t to db
    }

    /** The level of the room around [t]: 10th percentile of the 10 ms levels over 4 seconds (desktop: `room_floor`). */
    fun roomFloor(sound: Sound, t: Double): Double {
        val lv = levels(sound, maxOf(0.0, t - 2.0), t + 2.0) ?: return -90.0
        return Py.percentile(lv.second, 10.0)
    }

    /**
     * The quietest instant of [lo, hi], pulled towards [aimIn]; everything at the room's level is silence.
     * [kept]: the span (a, b) of a kept word — inside it only a true silence (quiet over [C.CUT_KEPT_SILENCE])
     * counts, so a plosive consonant closure never clips the end of a word (desktop: `cut_point`).
     */
    fun cutPoint(sound: Sound?, lo: Double, hi: Double, aimIn: Double, kept: Pair<Double, Double>? = null): Double {
        val aim = minOf(maxOf(aimIn, lo), hi)
        if (sound == null || hi - lo < 0.03) return aim
        val pad = if (kept != null) C.CUT_KEPT_SILENCE else 0.0
        val (tAll, dbRaw) = levels(sound, maxOf(0.0, lo - pad), hi + pad) ?: return aim
        var dbAll = dbRaw
        if (kept != null) {
            val w = (C.CUT_KEPT_SILENCE / 0.01).roundToInt() or 1
            if (dbAll.size >= w) {
                val half = w / 2
                val n = dbAll.size
                val dilated = DoubleArray(n) { i ->
                    var m = Double.NEGATIVE_INFINITY
                    for (d in -half..half) {
                        val v = dbAll[(i + d).coerceIn(0, n - 1)]
                        if (v > m) m = v
                    }
                    m
                }
                val held = DoubleArray(n) { i ->
                    var m = Double.POSITIVE_INFINITY
                    for (d in -half..half) {
                        val v = dilated[(i + d).coerceIn(0, n - 1)]
                        if (v < m) m = v
                    }
                    m
                }
                dbAll = DoubleArray(n) { i -> if (tAll[i] > kept.first && tAll[i] < kept.second) held[i] else dbAll[i] }
            }
        }
        val floor = roomFloor(sound, aim) + C.CUT_FLOOR_ROOM
        var bestT = Double.NaN
        var bestCost = Double.POSITIVE_INFINITY
        for (i in tAll.indices) {
            val ti = tAll[i]
            if (ti < lo || ti > hi) continue
            val cost = maxOf(dbAll[i], floor) + C.CUT_PULL * abs(ti - aim)
            if (cost < bestCost) { bestCost = cost; bestT = ti }
        }
        return if (bestT.isNaN()) aim else bestT
    }

    /** How far a cut may look into [token]: half a word ([C.CUT_REACH] at most), more into a pause (desktop: `_into`). */
    private fun into(token: Token, sidePauseReach: Double = C.CUT_REACH_PAUSE): Double {
        val length = maxOf(0.0, token.end - token.start)
        return if (token.text == null) minOf(sidePauseReach, length) else minOf(C.CUT_REACH, length / 2.0)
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
     * Ranges of tokens → pieces kept (desktop: `compute_cuts`).
     * [removed] marks the tokens struck out on purpose inside what is kept: a join over struck words
     * only is a removal (straight cut). A join over text left unhighlighted goes from one passage to
     * another ([Cut.passage]); with [passageFade] > 0 those joins fade to/from black.
     */
    fun compute(
        sound: Sound?, tokens: List<Token>, ranges: List<IntRange>, fade: Double, duration: Double,
        inverse: Boolean = false, estimated: Boolean = false,
        removed: BooleanArray? = null, passageFade: Double = 0.0,
        reach: Double = C.ESTIMATED_PLAY,
    ): List<Cut> {
        val n = tokens.size
        var clean = cleanRanges(ranges, n)
        if (inverse) clean = complement(clean, n)
        if (clean.isEmpty()) return emptyList()
        val endMedia = if (duration > 0) duration else tokens.last().end

        fun between(a: Int, b: Int): Boolean {
            if (inverse || b < a) return false
            if (removed == null) return true
            for (k in a..b) if (k !in removed.indices || !removed[k]) return true
            return false
        }

        val play = if (estimated) reach else 0.0

        class M(
            var d: Double, var f: Double, val fi: Double, val fo: Double,
            var rangeLast: Int, val rangeFirst: Int, val passage: Boolean, val vi: Boolean, var vo: Boolean,
        )
        val cuts = ArrayList<M>()
        for ((idx, r) in clean.withIndex()) {
            val i = r.first
            val j = r.last
            val dRaw = tokens[i].start
            val fRaw = tokens[j].end
            val passage = idx > 0 && between(clean[idx - 1].last + 1, i - 1)
            val fadeIn = passage && passageFade > 0
            val fadeOut = passageFade > 0 && !inverse && (idx == clean.size - 1 || between(j + 1, clean[idx + 1].first - 1))
            val fadeBefore = if (fadeIn) passageFade else fade
            val fadeAfter = if (fadeOut) passageFade else fade

            var d = if (i == 0) {
                0.0
            } else {
                val before = tokens[i - 1]
                val gap = minOf(C.CUT_REACH_PAUSE, maxOf(0.0, dRaw - before.end))
                val lo = maxOf(0.0, dRaw - gap - into(before) - play)
                val hi = minOf(fRaw, dRaw + into(tokens[i], 0.5 * C.CUT_REACH_PAUSE) + play)
                val air = margins(fadeBefore).first
                val aim = dRaw - (if (before.text == null) air else minOf(air, gap))
                cutPoint(sound, lo, hi, aim, kept = if (tokens[i].text == null) null else (dRaw to tokens[i].end))
            }
            var f = if (j == n - 1) {
                endMedia
            } else {
                val after = tokens[j + 1]
                val gap = minOf(C.CUT_REACH_PAUSE, maxOf(0.0, after.start - fRaw))
                val lo = maxOf(d, fRaw - into(tokens[j], 0.5 * C.CUT_REACH_PAUSE) - play)
                val hi = minOf(endMedia, fRaw + gap + into(after) + play)
                val air = margins(fadeAfter).second
                val aim = fRaw + (if (after.text == null) air else minOf(air, gap))
                cutPoint(sound, lo, hi, aim, kept = if (tokens[j].text == null) null else (tokens[j].start to fRaw))
            }
            if (inverse && i == 0) d = 0.0
            if (inverse && j == n - 1) f = endMedia
            if (cuts.isNotEmpty() && d < cuts.last().f) {
                val last = cuts.last()
                if (f - last.d < 0.10) {
                    last.f = maxOf(last.f, f)
                    last.rangeLast = j
                    last.vo = fadeOut
                    continue
                }
                val lo = d
                val hi = last.f
                var middle = cutPoint(sound, lo, hi, (lo + hi) / 2.0)
                middle = minOf(maxOf(middle, last.d + 0.05), maxOf(last.d + 0.05, f - 0.05))
                last.f = middle
                d = middle
            }
            if (f - d < 0.05) continue
            val fi = if (fadeBefore > 0) minOf(maxOf(dRaw - d, 0.03), fadeBefore) else C.ANTI_CLICK
            val fo = if (fadeAfter > 0) minOf(maxOf(f - fRaw, 0.03), fadeAfter) else C.ANTI_CLICK
            // Never a fade from black at the very start: the first frame is the thumbnail the social networks show.
            cuts += M(d, f, fi, fo, rangeLast = j, rangeFirst = i, passage = passage, vi = fadeIn && cuts.isNotEmpty(), vo = fadeOut)
        }
        return cuts.map { c ->
            val half = (c.f - c.d) / 2.0
            Cut(
                Py.round3(c.d), Py.round3(c.f),
                Py.round3(minOf(c.fi, half)), Py.round3(minOf(c.fo, half)),
                c.vi, c.vo, c.rangeFirst..c.rangeLast, c.passage,
            )
        }
    }

    /** The length of the edit, in seconds. */
    fun length(cuts: List<Cut>): Double = cuts.sumOf { it.f - it.d }
}
