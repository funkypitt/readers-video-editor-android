package com.freedomfighter.readersvideoeditor.export

import android.content.Context
import com.freedomfighter.readersvideoeditor.R
import com.freedomfighter.readersvideoeditor.cut.C
import com.freedomfighter.readersvideoeditor.cut.Cut
import com.freedomfighter.readersvideoeditor.cut.Token
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The log of an edit, a plain text written beside it: what was kept, what was removed, where,
 * with what fades, and the words of each — as the desktop app writes it (`log_text`), in the
 * phone's language.
 */
object EditLog {
    fun hmsm(t: Double): String {
        val ms = Math.round(maxOf(0.0, t) * 1000)
        val h = ms / 3_600_000; val m = ms % 3_600_000 / 60_000; val s = ms % 60_000 / 1000
        return "%02d:%02d:%02d.%03d".format(h, m, s, ms % 1000)
    }

    private fun secs(ctx: Context, t: Double, digits: Int = 3) = "%.${digits}f ".format(t) + ctx.getString(R.string.log_s)

    /** Text cut to lines of at most 72 characters, each line indented. */
    private fun para(text: String, indent: String, empty: String): List<String> {
        val words = text.split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return listOf(indent + empty)
        val out = ArrayList<String>()
        val line = StringBuilder(indent)
        for (w in words) {
            if (line.length > indent.length && line.length + 1 + w.length > 72) { out += line.toString(); line.setLength(0); line.append(indent) }
            if (line.length > indent.length) line.append(' ')
            line.append(w)
        }
        if (line.length > indent.length) out += line.toString()
        return out
    }

    fun text(
        ctx: Context, sourceName: String, outName: String, duration: Double, tokens: List<Token>, cuts: List<Cut>,
        cutMode: Boolean, opts: ExportOptions, video: Boolean,
    ): String {
        fun s(id: Int, vararg a: Any) = ctx.getString(id, *a)
        fun label(id: Int) = "%-18s: ".format(s(id))
        val blank = "%-18s  ".format("")
        val kept = cuts.sumOf { it.f - it.d }
        val title = s(R.string.log_title)
        val without = s(R.string.log_without)
        val hasPassageFades = opts.betweenFade && cuts.any { it.vi || it.vo }
        val fadeAsked = if (hasPassageFades) C.PASSAGE_FADE else C.SOUND_FADE
        fun textOf(a: Int, b: Int) = com.freedomfighter.readersvideoeditor.cut.Spread.joinWords(
            (maxOf(0, a)..minOf(b, tokens.size - 1)).map { i ->
                tokens[i].text ?: s(R.string.log_without_n, secs(ctx, tokens[i].end - tokens[i].start, 1))
            }
        )
        val when_ = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(Date())
        val L = arrayListOf(
            title, "=".repeat(title.length), "",
            label(R.string.log_original) + sourceName,
            blank + s(R.string.log_duration, hmsm(duration)),
            label(R.string.log_edit) + outName,
            blank + s(R.string.log_duration_on, hmsm(kept), when_),
            label(R.string.log_setting) + s(if (cutMode) R.string.log_setting_cut else R.string.log_setting_keep),
            label(R.string.log_fade) + secs(ctx, fadeAsked, 2) + " " + s(R.string.log_fade_note),
        )
        if (video) {
            L += label(R.string.log_picture) + (if (!hasPassageFades) s(R.string.log_straight)
                                                else s(R.string.log_fade_between, secs(ctx, C.PASSAGE_FADE, 1)))
            if (opts.square) L += label(R.string.log_frame) + s(R.string.log_square)
        }
        L += listOf(label(R.string.log_pieces) + cuts.size, label(R.string.log_removed_all) + hmsm(maxOf(0.0, duration - kept)), "",
            s(R.string.log_times), "")

        fun removed(start: Double, end: Double, a: Int, b: Int) {
            if (end - start < 0.05) return
            L += "  ${s(R.string.log_removed)}  ${hmsm(start)} → ${hmsm(end)}   (${secs(ctx, end - start)})"
            L += if (a <= b) para(textOf(a, b), "    ", without) else listOf("    $without")
            L += ""
        }
        if (cuts.isEmpty()) return L.joinToString("\n") + "\n"
        removed(0.0, cuts[0].d, 0, cuts[0].range.first - 1)
        var position = 0.0
        for ((k, c) in cuts.withIndex()) {
            val dur = c.f - c.d
            L += "-".repeat(72)
            L += s(R.string.log_piece, k + 1)
            L += "  %-16s %s → %s   (%s)".format(s(R.string.log_in_original), hmsm(c.d), hmsm(c.f), secs(ctx, dur))
            L += "  %-16s %s → %s".format(s(R.string.log_in_edit), hmsm(position), hmsm(position + dur))
            L += "  %-16s %s".format(s(R.string.log_sound), s(R.string.log_fades, secs(ctx, c.fi), secs(ctx, c.fo)))
            if (video) {
                L += "  %-16s %s".format(s(R.string.log_picture).lowercase(),
                    if (hasPassageFades)
                        s(if (c.vi) R.string.log_pic_in_fade else R.string.log_pic_in_straight) + ", " + s(if (c.vo) R.string.log_pic_out_fade else R.string.log_pic_out_straight)
                    else s(R.string.log_pic_straight))
            }
            L += "  " + s(R.string.log_text)
            L += para(textOf(c.range.first, c.range.last), "    ", without)
            L += ""
            position += dur
            if (k + 1 < cuts.size) removed(c.f, cuts[k + 1].d, c.range.last + 1, cuts[k + 1].range.first - 1)
        }
        removed(cuts.last().f, duration, cuts.last().range.last + 1, tokens.size - 1)
        return L.joinToString("\n") + "\n"
    }
}
