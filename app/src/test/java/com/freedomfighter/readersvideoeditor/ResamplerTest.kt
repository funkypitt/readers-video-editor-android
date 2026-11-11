package com.freedomfighter.readersvideoeditor

import com.freedomfighter.readers.speech.audio.Pcm
import com.freedomfighter.readers.speech.audio.Resample
import com.freedomfighter.readersvideoeditor.cut.Resampler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/** The streaming resampler gives the module's numbers, pieces or not. */
class ResamplerTest {
    private fun signal(rate: Int, seconds: Double): FloatArray {
        val r = Random(3)
        return FloatArray((rate * seconds).toInt()) { i ->
            (0.4 * sin(2 * Math.PI * 220.0 * i / rate) + 0.2 * sin(2 * Math.PI * 3100.0 * i / rate) + 0.05 * (r.nextDouble() - 0.5)).toFloat()
        }
    }

    private fun check(inRate: Int, cuts: List<Int>) {
        val x = signal(inRate, 3.0)
        val reference = Resample.to(Pcm(x, inRate), 16_000).samples
        val rs = Resampler(inRate, 16_000)
        val parts = ArrayList<FloatArray>()
        var from = 0
        for (c in cuts + x.size) { parts += rs.push(x.copyOfRange(from, c)); from = c }
        parts += rs.finish()
        val out = FloatArray(parts.sumOf { it.size }).also { var k = 0; for (p in parts) { p.copyInto(it, k); k += p.size } }
        assertEquals("$inRate: length", reference.size, out.size)
        var worst = 0.0
        for (i in out.indices) worst = maxOf(worst, abs(out[i] - reference[i]).toDouble())
        assertTrue("$inRate: largest difference $worst", worst < 1e-4)
    }

    @Test fun from48k() = check(48_000, listOf(1_000, 1_001, 70_000, 70_017))
    @Test fun from44k1() = check(44_100, listOf(10, 44_100, 90_001))
    @Test fun from22k05() = check(22_050, listOf(5_000))
    @Test fun from8k() = check(8_000, listOf(3, 4, 5_555))
    @Test fun same() = check(16_000, listOf(100))
}
