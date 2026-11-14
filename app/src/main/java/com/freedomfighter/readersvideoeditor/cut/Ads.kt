package com.freedomfighter.readersvideoeditor.cut

import java.util.regex.Pattern

/**
 * Passages that look like advertisements, proposed to the person as cuts — never cut on their
 * own. The desktop app's rule (`looks_like_ad`, `paragraph_spans`, `ad_passages`), function for
 * function; the phrases are in [AdPatterns].
 */
object Ads {
    /** Unicode classes, so that `\b` and `\w` work on Cyrillic as in Python (Android's regex is Unicode already). */
    private fun compile(p: String): Pattern =
        runCatching { Pattern.compile(p, Pattern.UNICODE_CHARACTER_CLASS) }.getOrElse { Pattern.compile(p) }

    private val strong = AdPatterns.STRONG.values.flatten().map(::compile)
    private val weak = AdPatterns.WEAK.values.flatten().map(::compile)
    private val exceptions = AdPatterns.EXCEPTIONS.map(::compile)

    /** Lowercase, ’ ‘ ʼ → ', ё → е, spaces collapsed, then the exceptions blanked out (desktop: `ad_text`). */
    fun normalise(text: String): String {
        var t = text.lowercase().replace('\u2019', '\'').replace('\u2018', '\'').replace('\u02BC', '\'').replace('\u0451', '\u0435')
        t = t.replace('\u00A0', ' ').replace('\u202F', ' ').replace(Regex("\\s+"), " ")
        for (ex in exceptions) {
            val m = ex.matcher(t)
            val sb = StringBuffer()
            while (m.find()) m.appendReplacement(sb, " ".repeat(m.group().length))
            m.appendTail(sb)
            t = sb.toString()
        }
        return t
    }

    /** One strong phrase, or two different weak ones (desktop: `looks_like_ad`). */
    fun looksLikeAd(text: String): Boolean {
        val t = normalise(text)
        if (strong.any { it.matcher(t).find() }) return true
        return weak.count { it.matcher(t).find() } >= 2
    }

    /** The Reader's paragraph rule: a pause of 2 s, of 0.9 s after a sentence, or 0.25 s once 900 characters are written. */
    fun startsParagraph(gap: Double, newSentence: Boolean, chars: Int): Boolean =
        gap >= 2.0 || (newSentence && gap >= 0.9) || (newSentence && chars >= 900 && gap >= 0.25)

    /** The paragraphs as first..last token; a passage without words ends one (desktop: `paragraph_spans`). */
    fun paragraphSpans(tokens: List<Token>): List<IntRange> {
        val spans = ArrayList<IntRange>()
        var a = -1; var chars = 0; var prevSentence: Int? = null; var prevEnd = 0.0
        for ((i, t) in tokens.withIndex()) {
            val text = t.text
            if (text == null) { if (a >= 0) spans += a..(i - 1); a = -1; continue }
            if (a < 0) { a = i; chars = 0 }
            else if (startsParagraph(t.start - prevEnd, t.sentence != prevSentence, chars)) { spans += a..(i - 1); a = i; chars = 0 }
            chars += text.length + 1
            prevSentence = t.sentence; prevEnd = t.end
        }
        if (a >= 0) spans += a..(tokens.size - 1)
        return spans
    }

    /**
     * The paragraphs whose words look like an ad, as first..last token; neighbouring ones are one
     * passage, with the passages without words between them (desktop: `ad_passages`).
     */
    fun inTranscript(tokens: List<Token>): List<IntRange> {
        val out = ArrayList<IntRange>()
        for (span in paragraphSpans(tokens)) {
            if (!looksLikeAd(span.mapNotNull { tokens[it].text }.joinToString(" "))) continue
            if (out.isNotEmpty() && (out.last().last + 1 until span.first).all { tokens[it].text == null }) out[out.size - 1] = out.last().first..span.last
            else out += span
        }
        return out
    }

    /** A proposal's name across openings, so that a dismissal is remembered (desktop: `ad_key`). */
    fun key(source: String, start: Double, end: Double): String = String.format(java.util.Locale.ROOT, "%s:%.1f-%.1f", source, start, end)

    /** A passage to propose, by time: from SponsorBlock ([remote], with its [category]) or from the text. */
    data class Proposal(val key: String, val start: Double, val end: Double, val remote: Boolean, val category: String)

    /**
     * The passages to propose, by time: SponsorBlock's ([sponsorblock]: start, end, category),
     * then the text's ([text]: start, end) that overlap none of them; [dismissed] keys left out
     * (desktop: `ad_proposals`).
     */
    fun proposals(sponsorblock: List<Triple<Double, Double, String>>, text: List<Pair<Double, Double>>, dismissed: Set<String> = emptySet()): List<Proposal> {
        val items = ArrayList<Proposal>()
        for ((s, e, c) in sponsorblock) items += Proposal(key("sb", s, e), s, e, true, c)
        for ((a, b) in text) if (sponsorblock.none { a < it.second && it.first < b }) items += Proposal(key("tx", a, b), a, b, false, "sponsor")
        return items.filter { it.key !in dismissed }.sortedBy { it.start }
    }

    /** The tokens whose middle falls inside [start, end]; null when none (desktop: `ad_ranges`). */
    fun range(tokens: List<Token>, start: Double, end: Double): IntRange? {
        var first = -1; var last = -1
        for ((i, t) in tokens.withIndex()) {
            val mid = (t.start + t.end) / 2
            if (mid >= start && mid <= end) { if (first < 0) first = i; last = i }
        }
        return if (first < 0) null else first..last
    }
}
