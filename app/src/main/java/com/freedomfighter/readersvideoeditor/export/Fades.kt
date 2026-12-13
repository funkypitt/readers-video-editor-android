package com.freedomfighter.readersvideoeditor.export

import android.util.Log
import androidx.media3.common.C as M3
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.effect.RgbMatrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos

/** The raised cosine, (1 − cos πx) / 2: ffmpeg's `hsin` curve, the one the desktop app fades with. */
internal fun hsin(x: Double): Double = if (x <= 0) 0.0 else if (x >= 1) 1.0 else (1 - cos(PI * x)) / 2

/**
 * The sound of one kept piece faded in over [fadeIn] seconds and out over its last [fadeOut]
 * seconds, [length] seconds long. Frames are counted from the start of the piece (each piece
 * has its own processor); a fade of zero is still the ten milliseconds that keep a click away,
 * which the cutting method already put in [fadeIn] / [fadeOut].
 */
class FadeAudioProcessor(private val fadeIn: Double, private val fadeOut: Double, private val length: Double) : BaseAudioProcessor() {
    private var frame = 0L

    override fun onConfigure(format: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        when (format.encoding) {
            M3.ENCODING_PCM_16BIT, M3.ENCODING_PCM_FLOAT, M3.ENCODING_PCM_24BIT,
            M3.ENCODING_PCM_32BIT, M3.ENCODING_PCM_8BIT -> return format
            else -> throw AudioProcessor.UnhandledAudioFormatException(format)
        }
    }

    override fun onFlush() { frame = 0 }
    override fun onReset() { frame = 0 }

    private fun gain(frame: Long, rate: Int): Float {
        val t = frame.toDouble() / rate
        val a = if (fadeIn > 0) hsin(t / fadeIn) else 1.0
        val b = if (fadeOut > 0) hsin((length - t) / fadeOut) else 1.0
        return minOf(a, b).toFloat()
    }

    override fun queueInput(input: ByteBuffer) {
        val fmt = inputAudioFormat
        val channels = fmt.channelCount.coerceAtLeast(1)
        val rate = fmt.sampleRate.coerceAtLeast(1)
        val size = input.remaining()
        val out = replaceOutputBuffer(size)
        input.order(ByteOrder.nativeOrder()); out.order(ByteOrder.nativeOrder())
        when (fmt.encoding) {
            M3.ENCODING_PCM_FLOAT -> {
                while (input.remaining() >= 4 * channels) {
                    val g = gain(frame++, rate)
                    repeat(channels) { out.putFloat(input.float * g) }
                }
            }
            M3.ENCODING_PCM_32BIT -> {
                while (input.remaining() >= 4 * channels) {
                    val g = gain(frame++, rate).toDouble()
                    repeat(channels) {
                        val v = (input.int * g).toLong().coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
                        out.putInt(v)
                    }
                }
            }
            M3.ENCODING_PCM_24BIT -> {
                while (input.remaining() >= 3 * channels) {
                    val g = gain(frame++, rate)
                    repeat(channels) {
                        val b0 = input.get().toInt() and 0xFF
                        val b1 = input.get().toInt() and 0xFF
                        val b2 = input.get().toInt()
                        val s = (b2 shl 16) or (b1 shl 8) or b0
                        val v = (s * g).toInt().coerceIn(-8_388_608, 8_388_607)
                        out.put(v.toByte()); out.put((v shr 8).toByte()); out.put((v shr 16).toByte())
                    }
                }
            }
            M3.ENCODING_PCM_8BIT -> {
                while (input.remaining() >= channels) {
                    val g = gain(frame++, rate)
                    repeat(channels) {
                        val centered = (input.get().toInt() and 0xFF) - 128
                        val v = ((centered * g).toInt() + 128).coerceIn(0, 255)
                        out.put(v.toByte())
                    }
                }
            }
            else -> {
                while (input.remaining() >= 2 * channels) {
                    val g = gain(frame++, rate)
                    repeat(channels) { out.putShort((input.short * g).toInt().coerceIn(-32768, 32767).toShort()) }
                }
            }
        }
        input.position(input.limit())
        out.flip()
    }
}

/**
 * The picture of one kept piece faded from black ([fromBlack]) and to black ([toBlack]) over
 * [fade] seconds, [length] seconds long. Where Media3 starts counting a clipped piece's
 * timestamps is not said in its documentation (CHANTIER.md §9): the first timestamp the effect
 * is handed is taken as the piece's start, which holds whichever way it counts.
 */
class FadeToBlack(private val fromBlack: Boolean, private val toBlack: Boolean, private val fade: Double, private val length: Double, private val label: String) : RgbMatrix {
    @Volatile private var first = Long.MIN_VALUE

    override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray {
        if (first == Long.MIN_VALUE || presentationTimeUs < first) {
            first = presentationTimeUs
            Log.d("ReadersVideoEditor", "export: $label first frame at $presentationTimeUs µs")
        }
        val t = (presentationTimeUs - first) / 1e6
        var k = 1.0
        if (fade > 0 && fromBlack) k = minOf(k, hsin(t / fade))
        // Subtract ~1 frame (34 ms) at the end so the final encoded frame reaches full black (0.0).
        if (fade > 0 && toBlack) k = minOf(k, hsin(maxOf(0.0, length - 0.034 - t) / fade))
        val s = k.toFloat()
        return floatArrayOf(
            s, 0f, 0f, 0f,
            0f, s, 0f, 0f,
            0f, 0f, s, 0f,
            0f, 0f, 0f, 1f,
        )
    }
}
