package com.freedomfighter.readersvideoeditor

import com.freedomfighter.readersvideoeditor.cut.AdPatterns
import com.freedomfighter.readersvideoeditor.cut.Ads
import com.freedomfighter.readersvideoeditor.cut.Token
import com.freedomfighter.readersvideoeditor.ui.Mode
import com.freedomfighter.readersvideoeditor.ui.Suggestion
import com.freedomfighter.readersvideoeditor.ui.Workshop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/**
 * Passages that look like ads: the phrases in the text, the paragraphs they mark, the proposals,
 * and what accepting one does to the highlighting. Ported from the desktop's `tests/test_ads.py`
 * (same sentences, same expectations), so that the two apps stay in step.
 */
class AdsTest {
    private val ad = mapOf(
        "en" to listOf(
            "This video is sponsored by NordVPN.",
            "Today's sponsor is Squarespace, the all-in-one platform.",
            "This episode is brought to you by Athletic Greens.",
            "Get 20% off with promo code LINUS.",
            "Use code SAVE20 at checkout to save on your first order.",
            "Thanks to Brilliant for sponsoring this video.",
            "Head to squarespace.com and grab a free trial, link in the description."),
        "fr" to listOf(
            "Cette vidéo est sponsorisée par Dashlane.",
            "Avec le code promo SALUT, vous avez dix euros offerts.",
            "Merci à Le Slip Français, partenaire de cette vidéo.",
            "Cet épisode vous est offert par Qonto.",
            "Notre partenaire Holy vous offre 15 % de réduction, le lien en description."),
        "de" to listOf(
            "Dieses Video wird von Raid Shadow Legends gesponsert.",
            "Gesponsert von Squarespace.",
            "Mit dem Rabattcode HALLO bekommt ihr zehn Prozent.",
            "Dieses Video enthält Werbung für Holyfat.",
            "Der Link in der Beschreibung bringt euch 20 % Rabatt."),
        "es" to listOf(
            "Este vídeo está patrocinado por Audible.",
            "Usa el código de descuento HOLA en la tienda.",
            "Antes de empezar, unas palabras de nuestro patrocinador.",
            "Tienes un 30 % de descuento con el enlace en la descripción."),
        "pt" to listOf(
            "Este vídeo é patrocinado pela Hostinger.",
            "Use o cupom de desconto OI e economize.",
            "Antes de começar, uma palavra do nosso patrocinador.",
            "Com o código promocional TCHAU você ganha frete grátis."),
        "ru" to listOf(
            "Используйте промокод ПРИВЕТ, чтобы получить подарок.",
            "Спонсор этого видео — Скиллбокс.",
            "Этот выпуск спонсирует сервис доставки.",
            "Спонсор дарит скидку 20% по ссылке в описании."),
    )
    private val notAd = mapOf(
        "en" to listOf(
            "The bill was sponsored by Senator Warren and passed the House.",
            "The conference sponsored by the university drew two hundred people.",
            "You will find the link in the description if you want to read the study.",
            "Prices fell by 20 percent off-peak, and the code of conduct changed.",
            "We use code reviews to catch mistakes before they ship.",
            "A sponsor is a person who supports someone in recovery."),
        "fr" to listOf(
            "Le projet de loi parrainé par la députée a été adopté hier.",
            "Notre partenaire historique, la commune, a voté le budget.",
            "Le tournoi sponsorisé par la banque a été annulé.",
            "Le code de la route a changé au premier janvier."),
        "de" to listOf(
            "Die Studie wurde vom Ministerium gesponsert durch Steuergelder.",
            "Unser Sponsor im Verein ist die örtliche Bäckerei.",
            "Werbung im Fernsehen wirkt weniger als früher.",
            "Der Link in der Beschreibung führt zum Artikel."),
        "es" to listOf(
            "El proyecto de ley patrocinado por la senadora fue aprobado.",
            "Encontrarás el enlace en la descripción para leer el informe.",
            "El cupón de racionamiento era común en la posguerra."),
        "pt" to listOf(
            "O projeto de lei patrocinado pelo deputado foi votado.",
            "O link na descrição leva ao artigo completo.",
            "Trabalhamos em parceria com a prefeitura neste projeto."),
        "ru" to listOf(
            "Главный спонсор турнира отказался от участия.",
            "Ссылка в описании ведёт на статью.",
            "Цены выросли на 20 процентов за год."),
    )

    @Test fun adsAreSeen() { for ((lang, texts) in ad) for (t in texts) assertTrue("$lang: $t", Ads.looksLikeAd(t)) }

    @Test fun ordinarySpeechIsLeft() { for ((lang, texts) in notAd) for (t in texts) assertFalse("$lang: $t", Ads.looksLikeAd(t)) }

    @Test fun everyLanguageHasPhrases() {
        for (lang in listOf("en", "fr", "de", "es", "pt", "ru"))
            assertTrue(lang, AdPatterns.STRONG[lang]!!.isNotEmpty() && AdPatterns.WEAK[lang]!!.isNotEmpty())
    }

    @Test fun typographicApostrophe() {
        assertTrue(Ads.looksLikeAd("Today’s sponsor is Brilliant."))
        assertTrue(Ads.looksLikeAd("Partenaire de l’épisode : Qonto."))
    }

    /** Tokens one after the other (desktop: `tok`). */
    private fun tok(words: String, start: Double, sentence0: Int, step: Double = 0.4): List<Token> {
        val out = ArrayList<Token>()
        var t = start
        var sentence = sentence0
        for (w in words.split(" ")) {
            out += Token(w, t, t + step - 0.05, sentence)
            t += step
            if (w.last() in ".!?") sentence++
        }
        return out
    }

    // three paragraphs (2 s pauses), the middle two an ad, then a passage without words, an ad, and the talk again
    private val tokens = tok("Hello and welcome to the show.", 0.0, 0) +
        tok("This video is sponsored by Acme.", 5.0, 1) +
        tok("Use code ACME at checkout for 10% off.", 10.0, 2) +
        listOf(Token(null, 14.0, 20.0, 3)) +
        tok("Acme gives you a free trial, link in the description.", 20.0, 4) +
        tok("Back to our story about the river.", 30.0, 5)

    @Test fun paragraphs() {
        val spans = Ads.paragraphSpans(tokens)
        assertEquals(5, spans.size)
        assertEquals(0..5, spans[0])
    }

    @Test fun neighbouringAdsAreOnePassage() {
        val p = Ads.inTranscript(tokens)
        assertEquals(1, p.size)
        assertEquals("This", tokens[p[0].first].text)
        assertEquals("description.", tokens[p[0].last].text)
    }

    @Test fun paragraphRuleMatchesThePage() {
        val many = tok("One. Two three.", 0.0, 0) + tok("Four five.", 3.0, 2) + tok("Six.", 10.0, 3)
        assertEquals(listOf(0..2, 3..4, 5..5), Ads.paragraphSpans(many))
    }

    @Test fun proposals() {
        val sb = listOf(Triple(4.0, 9.0, "sponsor"))
        val items = Ads.proposals(sb, listOf(5.0 to 26.0, 40.0 to 50.0))
        assertEquals(listOf(true, false), items.map { it.remote })
        assertEquals(40.0, items[1].start, 0.0)
        assertEquals("sb:4.0-9.0", items[0].key)
        assertFalse(Ads.proposals(sb, listOf(40.0 to 50.0), dismissed = setOf(items[0].key))[0].remote)
    }

    /** A page on these tokens, its selection in a folder of its own. */
    private fun workshop(): Workshop {
        val dir = Files.createTempDirectory("ads").toFile()
        return Workshop(tokens, listOf(0), true, 40.0, java.io.File(dir, "selection.json"))
    }

    @Test fun rangesAndCuts() {
        val x = Ads.proposals(emptyList(), listOf(5.0 to 26.0)).single()
        val r = Ads.range(tokens, x.start, x.end)!!
        assertEquals("This" to "description.", tokens[r.first].text to tokens[r.last].text)
        val n = tokens.size
        val s = Suggestion(x.key, r, false)

        val cut = workshop().apply { mode = Mode.CUT }
        assertFalse(cut.isCut(r))
        cut.accept(listOf(s))
        assertTrue(cut.isCut(r))
        assertEquals(r.count(), (0 until n).count { cut.isMarked(it) })
        cut.undo()
        assertFalse(cut.isCut(r))

        val keep = workshop()
        assertFalse(keep.isCut(r))
        keep.accept(listOf(s))
        assertTrue(keep.isCut(r))
        assertEquals(Mode.KEEP, keep.mode)
        assertEquals(n - r.count(), (0 until n).count { keep.isMarked(it) })

        val partly = workshop()
        partly.sel = 0..2; partly.markSelected()
        assertTrue(partly.isCut(r))
    }

    @Test fun suggestionsOnThePage() {
        val ws = workshop()
        ws.loadSuggestions()
        assertEquals(1, ws.pending().size)
        ws.refuse(ws.pending())
        assertEquals(0, ws.pending().size)
        ws.loadSuggestions()
        assertEquals(0, ws.pending().size)
    }
}
