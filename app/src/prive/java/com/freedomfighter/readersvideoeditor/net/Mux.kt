package com.freedomfighter.readersvideoeditor.net

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/**
 * A picture-only MP4 and a sound-only M4A put together into one MP4, samples copied as they are:
 * no decoding, no encoding, seconds for an hour. What yt-dlp would ask ffmpeg to do.
 */
object Mux {
    fun join(video: File, audio: File, out: File) {
        val tmp = File(out.parentFile, out.name + ".part")
        tmp.delete()
        val vx = MediaExtractor().apply { setDataSource(video.path) }
        val ax = MediaExtractor().apply { setDataSource(audio.path) }
        val muxer = MediaMuxer(tmp.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            val vt = track(vx, "video/") ?: error("no picture in ${video.name}")
            val at = track(ax, "audio/") ?: error("no sound in ${audio.name}")
            vx.selectTrack(vt); ax.selectTrack(at)
            val vFormat = vx.getTrackFormat(vt)
            vFormat.getIntegerOrNull(MediaFormat.KEY_ROTATION)?.let { muxer.setOrientationHint(it) }
            val vOut = muxer.addTrack(vFormat)
            val aOut = muxer.addTrack(ax.getTrackFormat(at))
            muxer.start()
            val buf = ByteBuffer.allocate(4 shl 20)
            val info = MediaCodec.BufferInfo()
            for ((ex, dst) in listOf(vx to vOut, ax to aOut)) {
                while (true) {
                    val n = ex.readSampleData(buf, 0)
                    if (n < 0) break
                    info.set(0, n, ex.sampleTime, if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                    muxer.writeSampleData(dst, buf, info)
                    ex.advance()
                }
            }
            muxer.stop()
        } finally {
            runCatching { muxer.release() }; vx.release(); ax.release()
        }
        check(tmp.renameTo(out)) { "cannot write ${out.name}" }
    }

    private fun track(ex: MediaExtractor, prefix: String): Int? =
        (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith(prefix) == true }

    private fun MediaFormat.getIntegerOrNull(key: String): Int? = if (containsKey(key)) getInteger(key) else null
}
