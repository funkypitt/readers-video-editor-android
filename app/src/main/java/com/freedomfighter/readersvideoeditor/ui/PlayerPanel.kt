package com.freedomfighter.readersvideoeditor.ui

import android.content.Context
import android.net.Uri
import android.util.Log
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.freedomfighter.readersvideoeditor.R
import com.freedomfighter.readersvideoeditor.cut.Cut
import com.freedomfighter.readersvideoeditor.cut.Token

/**
 * The source played under the page: from a word, by steps, or as the edit will sound — the
 * removed passages skipped. Polled by the screen ([tick]) rather than listened to, so that the
 * jumps of the edit fall within a few hundredths of a second of their mark.
 */
class Playback(ctx: Context, uri: Uri) {
    val exo: ExoPlayer = ExoPlayer.Builder(ctx).build().apply {
        setMediaItem(MediaItem.fromUri(uri))
        prepare()
    }
    var positionMs by mutableLongStateOf(0L); private set
    var durationMs by mutableLongStateOf(0L); private set
    var playing by mutableStateOf(false); private set
    /** Asked to play and still filling up: the button shows it is on its way. */
    var waiting by mutableStateOf(false); private set
    /** The pieces being played one after the other, or null when playing the source as it is. */
    var edit by mutableStateOf<List<Cut>?>(null); private set
    private var piece = 0

    fun tick() {
        positionMs = exo.currentPosition
        if (exo.duration > 0) durationMs = exo.duration
        playing = exo.isPlaying
        waiting = exo.playWhenReady && exo.playbackState == Player.STATE_BUFFERING
        val cuts = edit ?: return
        if (!exo.playWhenReady) { edit = null; return }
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

    fun toggle() { if (exo.playWhenReady) { exo.pause(); edit = null } else { if (exo.playbackState == Player.STATE_ENDED) exo.seekTo(0); exo.play() } }

    fun skip(ms: Long) { edit = null; exo.seekTo((exo.currentPosition + ms).coerceIn(0, maxOf(0L, exo.duration))) }

    /** Plays the edit: each kept piece, one after the other. */
    fun playEdit(cuts: List<Cut>) {
        if (cuts.isEmpty()) return
        piece = 0
        edit = cuts
        Log.d(TAG, "edit: ${cuts.size} pieces, from ${(cuts[0].d * 1000).toLong()} ms")
        exo.seekTo((cuts[0].d * 1000).toLong()); exo.play()
    }

    fun stopEdit() { edit = null; exo.pause() }

    fun release() = exo.release()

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

/** The picture, letterboxed to its own shape, no controls of its own. */
@Composable
fun Picture(playback: Playback, width: Int, height: Int, maxHeight: Dp, modifier: Modifier = Modifier) {
    val ratio = if (width > 0 && height > 0) width.toFloat() / height else 16f / 9f
    Box(modifier.fillMaxWidth().heightIn(max = maxHeight).background(Color.Black), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { c ->
                PlayerView(c).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    player = playback.exo
                }
            },
            modifier = Modifier.aspectRatio(ratio, matchHeightConstraintsFirst = true),
            onRelease = { it.player = null },
        )
    }
}

/** −5 s, play / pause (with its waiting state), +10 s, where it is, and the edit played through. */
@Composable
fun PlayerControls(playback: Playback, canPlayEdit: Boolean, onPlayEdit: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Seg(stringResource(R.string.back_5), false, Modifier.weight(0.62f)) { playback.skip(-5_000) }
        Seg(
            when { playback.waiting -> "…"; playback.playing && playback.edit == null -> "❚❚"; else -> "▶" },
            active = playback.playing && playback.edit == null, modifier = Modifier.weight(0.7f),
            secondary = clock(playback.positionMs),
            spoken = stringResource(when { playback.waiting -> R.string.cd_waiting; playback.playing && playback.edit == null -> R.string.cd_pause; else -> R.string.cd_play }),
        ) { playback.toggle() }
        Seg(stringResource(R.string.forward_10), false, Modifier.weight(0.68f)) { playback.skip(10_000) }
        Seg(
            stringResource(if (playback.edit != null) R.string.stop_edit else R.string.listen_edit),
            active = playback.edit != null, modifier = Modifier.weight(2f), enabled = canPlayEdit || playback.edit != null,
        ) { if (playback.edit != null) playback.stopEdit() else onPlayEdit() }
    }
}
