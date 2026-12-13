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
        var vx: MediaExtractor? = null
        var ax: MediaExtractor? = null
        var muxer: MediaMuxer? = null
        var started = false
        try {
            vx = MediaExtractor().apply { setDataSource(video.path) }
            ax = MediaExtractor().apply { setDataSource(audio.path) }
            val vt = track(vx, "video/") ?: error("no picture in ${video.name}")
            val at = track(ax, "audio/") ?: error("no sound in ${audio.name}")
            vx.selectTrack(vt); ax.selectTrack(at)
            val vFormat = vx.getTrackFormat(vt)
            val aFormat = ax.getTrackFormat(at)
            muxer = MediaMuxer(tmp.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            vFormat.getIntegerOrNull(MediaFormat.KEY_ROTATION)?.let { muxer.setOrientationHint(it) }
            val vOut = muxer.addTrack(vFormat)
            val aOut = muxer.addTrack(aFormat)
            muxer.start()
            started = true
            val maxSize = maxOf(
                4 shl 20,
                vFormat.getIntegerOrNull(MediaFormat.KEY_MAX_INPUT_SIZE) ?: 0,
                aFormat.getIntegerOrNull(MediaFormat.KEY_MAX_INPUT_SIZE) ?: 0,
            )
            val buf = ByteBuffer.allocate(maxSize)
            val info = MediaCodec.BufferInfo()
            // Interleave video and audio packets in presentation-timestamp order for smooth seeking.
            var vDone = false
            var aDone = false
            while (!vDone || !aDone) {
                val vTime = if (vDone) Long.MAX_VALUE else vx.sampleTime
                val aTime = if (aDone) Long.MAX_VALUE else ax.sampleTime
                if (!vDone && vTime < 0) { vDone = true; continue }
                if (!aDone && aTime < 0) { aDone = true; continue }
                val useVideo = !vDone && (aDone || vTime <= aTime)
                val ex = if (useVideo) vx else ax
                val dst = if (useVideo) vOut else aOut
                val n = ex.readSampleData(buf, 0)
                if (n < 0) {
                    if (useVideo) vDone = true else aDone = true
                    continue
                }
                val pts = ex.sampleTime.coerceAtLeast(0L)
                val flags = if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                info.set(0, n, pts, flags)
                muxer.writeSampleData(dst, buf, info)
                ex.advance()
            }
            muxer.stop()
            started = false
        } catch (e: Exception) {
            tmp.delete()
            throw e
        } finally {
            if (started) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { vx?.release() }
            runCatching { ax?.release() }
        }
        if (!tmp.renameTo(out)) {
            out.delete()
            check(tmp.renameTo(out)) { "cannot write ${out.name}" }
        }
    }

    private fun track(ex: MediaExtractor, prefix: String): Int? =
        (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith(prefix) == true }

    private fun MediaFormat.getIntegerOrNull(key: String): Int? = if (containsKey(key)) getInteger(key) else null
}
