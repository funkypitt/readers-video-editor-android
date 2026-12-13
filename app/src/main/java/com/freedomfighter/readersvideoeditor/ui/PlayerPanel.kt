package com.freedomfighter.readersvideoeditor.ui

import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect
import android.content.Context
import android.net.Uri
import android.util.Log
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import androidx.media3.ui.PlayerView
import com.freedomfighter.readersvideoeditor.R
import com.freedomfighter.readersvideoeditor.cut.Cut
import com.freedomfighter.readersvideoeditor.cut.Token

/**
 * The source played under the page: from a word, by steps, by scrubbing, or as the edit will sound —
 * the removed passages skipped. Listens to [ExoPlayer] state transitions immediately and is polled
 * while playing so that the jumps of the edit fall within a few hundredths of a second of their mark.
 */
class Playback(ctx: Context, uri: Uri) {
    private val extractors = DefaultExtractorsFactory()
        .setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING)
        .setConstantBitrateSeekingEnabled(true)

    val exo: ExoPlayer = ExoPlayer.Builder(ctx)
        .setMediaSourceFactory(DefaultMediaSourceFactory(ctx, extractors))
        .build()

    var positionMs by mutableLongStateOf(0L); private set
    var durationMs by mutableLongStateOf(0L); private set
    var playing by mutableStateOf(false); private set
    /** Asked to play and still filling up: the button shows it is on its way. */
    var waiting by mutableStateOf(false); private set
    /** The pieces being played one after the other, or null when playing the source as it is. */
    var edit by mutableStateOf<List<Cut>?>(null); private set
    private var piece = 0
    private var firstFrameRendered = false

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            syncState()
        }

        override fun onRenderedFirstFrame() {
            firstFrameRendered = true
        }

        override fun onSurfaceSizeChanged(width: Int, height: Int) {
            if (width > 0 && height > 0 && !exo.playWhenReady && exo.playbackState == Player.STATE_READY) {
                nudgePausedFrame()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            syncState()
            if (playbackState == Player.STATE_READY && !exo.playWhenReady && !firstFrameRendered && exo.surfaceSize.width > 0) {
                nudgePausedFrame()
            }
        }
    }

    private fun nudgePausedFrame() {
        val pos = exo.currentPosition.coerceAtLeast(0L)
        // A seek to the position the player is already at is dropped as a no-op, and then no
        // frame reaches the new surface: the picture stayed black when a project was reopened.
        // One millisecond to the side is always a real seek.
        exo.seekTo(if (pos % 2L == 0L) pos + 1L else pos - 1L)
    }

    /**
     * Paused with a surface: ask for the frame once more. The picture calls this shortly after it
     * appears, because the one frame drawn on a surface that has just been made is sometimes not
     * shown, although the player counts it as rendered: the picture then stayed black until the
     * first touch of a control.
     */
    fun showPausedFrame() {
        if (!exo.playWhenReady && exo.playbackState == Player.STATE_READY && exo.surfaceSize.width > 0) {
            nudgePausedFrame()
        }
    }

    init {
        exo.addListener(listener)
        exo.setMediaItem(MediaItem.fromUri(uri))
        exo.prepare()
    }

    private fun syncState() {
        positionMs = exo.currentPosition.coerceAtLeast(0L)
        if (exo.duration > 0) durationMs = exo.duration
        playing = exo.isPlaying
        waiting = exo.playWhenReady && exo.playbackState == Player.STATE_BUFFERING
    }

    fun tick() {
        syncState()
        val cuts = edit ?: return
        if (!exo.playWhenReady) { edit = null; return }
        if (piece !in cuts.indices) { edit = null; return }
        val end = (cuts[piece].f * 1000).toLong()
        if (positionMs >= end - 15 || exo.playbackState == Player.STATE_ENDED) {
            if (piece + 1 < cuts.size) {
                piece++
                val to = (cuts[piece].d * 1000).toLong()
                Log.d(TAG, "edit: piece ${piece - 1} ends at $positionMs ms (mark $end), on to $to ms")
                exo.seekTo(to)
            } else {
                Log.d(TAG, "edit: last piece ends at $positionMs ms (mark $end)")
                exo.pause(); edit = null
            }
        }
    }

    /** Plays from [seconds] into the source. */
    fun playFrom(seconds: Double) { edit = null; exo.seekTo((seconds * 1000).toLong()); exo.play() }

    /** Seeks to [ms] without forcing playback when paused. */
    fun seekTo(ms: Long) {
        edit = null
        val limit = if (exo.duration > 0) exo.duration else maxOf(durationMs, ms)
        val target = ms.coerceIn(0L, maxOf(0L, limit))
        positionMs = target
        exo.seekTo(target)
    }

    fun toggle() {
        if (exo.playWhenReady) { exo.pause(); edit = null }
        else { if (exo.playbackState == Player.STATE_ENDED) exo.seekTo(0); exo.play() }
        syncState()
    }

    fun skip(ms: Long) {
        edit = null
        val limit = if (exo.duration > 0) exo.duration else durationMs
        val target = (exo.currentPosition + ms).coerceIn(0L, maxOf(0L, limit))
        positionMs = target
        exo.seekTo(target)
    }

    /** Plays the edit: each kept piece, one after the other. */
    fun playEdit(cuts: List<Cut>) {
        if (cuts.isEmpty()) return
        piece = 0
        edit = cuts
        Log.d(TAG, "edit: ${cuts.size} pieces, from ${(cuts[0].d * 1000).toLong()} ms")
        exo.seekTo((cuts[0].d * 1000).toLong()); exo.play()
        syncState()
    }

    fun stopEdit() { edit = null; exo.pause(); syncState() }

    fun release() {
        exo.removeListener(listener)
        exo.release()
    }

    companion object {
        const val TAG = "ReadersVideoEditor"

        /** The token being heard at [ms], or −1 between words. */
        fun tokenAt(tokens: List<Token>, ms: Long): Int {
            val t = ms / 1000.0
            var lo = 0; var hi = tokens.size - 1; var found = -1
            while (lo <= hi) { val mid = (lo + hi) / 2; if (tokens[mid].start <= t) { found = mid; lo = mid + 1 } else hi = mid - 1 }
            return if (found >= 0 && t <= tokens[found].end + 0.25) found else -1
        }
    }
}

/**
 * The picture, letterboxed to its own shape on a TextureView with a transparent shutter so the
 * first video frame is visible immediately while paused and across portrait/landscape rotations.
 */
@Composable
fun Picture(playback: Playback, width: Int, height: Int, maxHeight: Dp, modifier: Modifier = Modifier) {
    val ratio = if (width > 0 && height > 0) width.toFloat() / height else 16f / 9f
    LaunchedEffect(playback) {
        for (wait in longArrayOf(400L, 800L, 1500L)) { delay(wait); playback.showPausedFrame() }
    }
    Box(modifier.fillMaxWidth().heightIn(max = maxHeight).background(Color.Black), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { c ->
                (LayoutInflater.from(c).inflate(R.layout.player_texture_view, null) as PlayerView).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    keepScreenOn = true
                    player = playback.exo
                    if (!playback.exo.playWhenReady && playback.exo.playbackState == Player.STATE_READY) {
                        playback.exo.seekTo(playback.exo.currentPosition)
                    }
                }
            },
            update = { view ->
                if (view.player !== playback.exo) {
                    view.player = playback.exo
                    if (!playback.exo.playWhenReady && playback.exo.playbackState == Player.STATE_READY) {
                        playback.exo.seekTo(playback.exo.currentPosition)
                    }
                }
            },
            modifier = Modifier.aspectRatio(ratio, matchHeightConstraintsFirst = true),
            onRelease = { it.player = null },
        )
    }
}

/** Seek bar with timestamps, −5 s, play / pause (with its waiting state), +10 s, and the edit played through. */
@Composable
fun PlayerControls(
    playback: Playback,
    canPlayEdit: Boolean,
    onPlayEdit: () -> Unit,
    fallbackDurationMs: Long = 0L,
) {
    val colors = LocalColors.current
    val totalMs = if (playback.durationMs > 0) playback.durationMs else fallbackDurationMs
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth < 380.dp
        Column(Modifier.fillMaxWidth()) {
            if (totalMs > 0L) {
                val fraction = (playback.positionMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
                val trackColor = colors.rule
                val fillColor = colors.accent
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = rowPadH, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Small(clock(playback.positionMs), maxLines = 1)
                    Canvas(
                        Modifier
                            .weight(1f)
                            .height(26.dp)
                            .padding(horizontal = 10.dp)
                            .pointerInput(totalMs) {
                                detectTapGestures { offset ->
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    playback.seekTo(((offset.x / w).coerceIn(0f, 1f) * totalMs).toLong())
                                }
                            }
                            .pointerInput(totalMs) {
                                detectHorizontalDragGestures { change, _ ->
                                    change.consume()
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    playback.seekTo(((change.position.x / w).coerceIn(0f, 1f) * totalMs).toLong())
                                }
                            },
                    ) {
                        val y = size.height / 2f
                        val stroke = 3.dp.toPx()
                        drawLine(trackColor, Offset(0f, y), Offset(size.width, y), strokeWidth = stroke, cap = StrokeCap.Round)
                        val x = size.width * fraction
                        drawLine(fillColor, Offset(0f, y), Offset(x, y), strokeWidth = stroke, cap = StrokeCap.Round)
                        drawCircle(fillColor, radius = 5.5.dp.toPx(), center = Offset(x, y))
                    }
                    Small(clock(totalMs), maxLines = 1)
                }
            }
            val playGlyph = when { playback.waiting -> "…"; playback.playing && playback.edit == null -> "❚❚"; else -> "▶" }
            val playSpoken = stringResource(when {
                playback.waiting -> R.string.cd_waiting
                playback.playing && playback.edit == null -> R.string.cd_pause
                else -> R.string.cd_play
            })
            if (compact) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Seg(stringResource(R.string.back_5), false, Modifier.weight(1f)) { playback.skip(-5_000) }
                    Seg(playGlyph, active = playback.playing && playback.edit == null, modifier = Modifier.weight(1f),
                        secondary = if (totalMs <= 0L) clock(playback.positionMs) else null, spoken = playSpoken) { playback.toggle() }
                    Seg(stringResource(R.string.forward_10), false, Modifier.weight(1f)) { playback.skip(10_000) }
                }
                Seg(
                    stringResource(if (playback.edit != null) R.string.stop_edit else R.string.listen_edit),
                    active = playback.edit != null, modifier = Modifier.fillMaxWidth(), enabled = canPlayEdit || playback.edit != null,
                ) { if (playback.edit != null) playback.stopEdit() else onPlayEdit() }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Seg(stringResource(R.string.back_5), false, Modifier.weight(0.62f)) { playback.skip(-5_000) }
                    Seg(playGlyph, active = playback.playing && playback.edit == null, modifier = Modifier.weight(0.52f),
                        secondary = if (totalMs <= 0L) clock(playback.positionMs) else null, spoken = playSpoken) { playback.toggle() }
                    Seg(stringResource(R.string.forward_10), false, Modifier.weight(0.66f)) { playback.skip(10_000) }
                    Seg(
                        stringResource(if (playback.edit != null) R.string.stop_edit else R.string.listen_edit),
                        active = playback.edit != null, modifier = Modifier.weight(2.20f), enabled = canPlayEdit || playback.edit != null,
                    ) { if (playback.edit != null) playback.stopEdit() else onPlayEdit() }
                }
            }
        }
    }
}
