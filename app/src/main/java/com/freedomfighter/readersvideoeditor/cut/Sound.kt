package com.freedomfighter.readersvideoeditor.cut

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A mono sound read by ranges, never whole: an hour at 16 kHz is 115 MB of samples as shorts and
 * twice that as floats, which a telephone must not hold at once.
 */
interface Sound {
    val rate: Int
    val frames: Long
    /** [count] samples from [start], as doubles in −1..1; fewer near the end. */
    fun read(start: Long, count: Int): DoubleArray
}

/** A sound already in memory (tests, and short pieces). */
class ArraySound(private val x: DoubleArray, override val rate: Int) : Sound {
    override val frames: Long get() = x.size.toLong()
    override fun read(start: Long, count: Int): DoubleArray {
        val a = start.coerceIn(0, frames).toInt()
        val b = (start + count).coerceIn(0, frames).toInt()
        return x.copyOfRange(a, b)
    }
}

/** Raw 16-bit little-endian mono samples in a file: the project's `audio16k.pcm`. */
class PcmFileSound(private val file: File, override val rate: Int = 16_000) : Sound, AutoCloseable {
    private val raf = RandomAccessFile(file, "r")
    override val frames: Long get() = raf.length() / 2

    override fun read(start: Long, count: Int): DoubleArray {
        val a = start.coerceIn(0, frames)
        val b = (start + count).coerceIn(0, frames)
        val n = (b - a).toInt()
        if (n <= 0) return DoubleArray(0)
        val bytes = ByteArray(n * 2)
        synchronized(raf) {
            raf.seek(a * 2)
            raf.readFully(bytes)
        }
        val sb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return DoubleArray(n) { sb.get(it) / 32768.0 }
    }

    /** The same samples as floats, the form whisper takes: half the memory of [read]. */
    fun readFloats(start: Long, count: Int): FloatArray {
        val a = start.coerceIn(0, frames)
        val b = (start + count).coerceIn(0, frames)
        val n = (b - a).toInt()
        if (n <= 0) return FloatArray(0)
        val bytes = ByteArray(n * 2)
        synchronized(raf) {
            raf.seek(a * 2)
            raf.readFully(bytes)
        }
        val sb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return FloatArray(n) { sb.get(it) / 32768f }
    }

    override fun close() = raf.close()
}
