package com.freedomfighter.readersvideoeditor.cut

/**
 * The phrases that mark an advertisement in what is said, by language — the one list, copied
 * entry for entry from the desktop app (`readers_video_editor.py`: `AD_STRONG`, `AD_WEAK`,
 * `AD_EXCEPTIONS`, 1.12.0) so the two propose the same passages. Change both together.
 *
 * One STRONG phrase is enough for its paragraph; WEAK phrases only count when two different ones
 * are there. EXCEPTIONS are blanked out first (a bill "sponsored by" a senator is news, not an
 * ad). Every language's phrases are tried on every text. The text is lowercased, ’ ‘ ʼ → ',
 * ё → е, spaces collapsed ([Ads.normalise]). Python `re` syntax, which Kotlin reads the same with
 * Unicode character classes (`\b` and `\w` on Cyrillic too).
 *
 * Conservative on purpose: a missed advertisement costs one highlight; a passage cut that was
 * not one costs a part of the video the person may not notice is gone.
 */
object AdPatterns {
    val STRONG: Map<String, List<String>> = linkedMapOf(
        "en" to listOf(
            """\bsponsored by\b""",
            """\btoday'?s sponsor\b""",
            """\bour sponsor (today|for (this|today'?s) (video|episode|show))\b""",
            """\b(this|the) (video|episode|podcast|show)'?s sponsor\b""",
            """\bsponsor of (this|today'?s) (video|episode|show|podcast)\b""",
            """\bfor sponsoring (this|today'?s|the) (video|episode|show|podcast)\b""",
            """\bbrought to you by\b""",
            """\b(promo|discount|coupon) code\b""",
            """\b(use|enter) (my |the )?code [\w-]+ (at checkout|for \d|to get \d)""",
        ),
        "fr" to listOf(
            """\bsponsoris[ée]e?s? par\b""",
            """\bcode (promo|promotionnel|de r[ée]duction|r[ée]duc)\b""",
            """\bpartenaire (de cette vid[ée]o|de cet [ée]pisode|du jour|de la vid[ée]o|de l'[ée]pisode)\b""",
            """\bvous est offerte? par\b""",
        ),
        "de" to listOf(
            """\bgesponsert (von|durch)\b""",
            """\b(video|folge|episode|podcast|stream) (wird|ist|wurde) (heute )?(von ([\w-]+ ){1,4})?gesponsert\b""",
            """\b(rabatt|gutschein|promo|aktions)-?code\b""",
            """\b(heutiger|heutigen|heutige) sponsor\b""",
            """\bsponsor (dieses|des heutigen) (videos?|folge|episode)\b""",
            """\b(enthält|beinhaltet) (bezahlte )?werbung\b""",
        ),
        "es" to listOf(
            """\bpatrocinad[oa]s? por\b""",
            """\bc[óo]digo (de descuento|promocional|promo)\b""",
            """\bnuestro patrocinador\b""",
            """\bpatrocinador (de hoy|del d[íi]a|de este (v[íi]deo|episodio|programa))\b""",
            """\bpor patrocinar (este|el) (v[íi]deo|episodio|programa)\b""",
        ),
        "pt" to listOf(
            """\bpatrocinad[oa]s? (por|pel[oa])\b""",
            """\bc[óo]digo (de desconto|promocional|promo)\b""",
            """\bcupom de desconto\b""",
            """\bnosso patrocinador\b""",
            """\bpatrocinador (de hoje|do dia|deste (v[íi]deo|epis[óo]dio|programa))\b""",
        ),
        "ru" to listOf(
            """\bпромокод\w*""",
            """\bспонсор(ом)? (этого|сегодняшнего|нашего) (видео|выпуска|ролика|подкаста)\b""",
            """\b(видео|выпуск|ролик|подкаст)\w* спонсиру\w*""",
            """\bрекламн\w+ интеграци\w*""",
            """\bпартнер\w* (этого|сегодняшнего) (видео|выпуска|ролика)\b""",
        ),
    )
    val WEAK: Map<String, List<String>> = linkedMapOf(
        "en" to listOf(
            """\blinks? (is |are )?(in the (description|show notes)|below)\b""",
            """\b\d+ ?(%|percent|per cent) off\b(?!-)""",
            """\bat checkout\b""",
            """\bfree trial\b""",
            """\buse (my |the )?code\b""",
            """\b(go|head over|head) to [\w-]+ ?(\.|dot) ?(com|io|co|net|org)\b""",
            """\bexclusive (offer|deal|discount)\b""",
        ),
        "fr" to listOf(
            """\bnotre partenaire\b""",
            """\ben partenariat avec\b""",
            """\blien (en|dans la|dans ma) (description|bio)\b""",
            """\bparrain[ée]e?s? par\b""",
            """\b\d+ ?(%|pour ?cent) de (r[ée]duction|remise)\b""",
            """\boffre (exclusive|sp[ée]ciale)\b""",
            """\bavec le code\b""",
        ),
        "de" to listOf(
            """\bunser(em|en)? sponsor\b""",
            """\blinks? in der (video)?beschreibung\b""",
            """\b\d+ ?(%|prozent) rabatt\b""",
            """\bin kooperation mit\b""",
            """\bmit dem code\b""",
            """\bexklusives? angebot\b""",
        ),
        "es" to listOf(
            """\benlaces? (en|de) la descripci[óo]n\b""",
            """\b\d+ ?(%|por ?ciento) de descuento\b""",
            """\bcup[óo]n\b""",
            """\ben colaboraci[óo]n con\b""",
            """\bcon el c[óo]digo\b""",
            """\boferta exclusiva\b""",
        ),
        "pt" to listOf(
            """\blinks? na descri[çc][ãa]o\b""",
            """\b\d+ ?(%|por ?cento) de desconto\b""",
            """\bcupom\b""",
            """\bem parceria com\b""",
            """\bcom o c[óo]digo\b""",
        ),
        "ru" to listOf(
            """\bспонсор\w*""",
            """\b(по )?ссылк\w* (в|под) (описании|видео)\b|\bпо ссылке\b""",
            """\bскидк\w* (в |до )?\d+ ?(%|процент\w*)|\b\d+ ?(%|процент\w*) скидк\w*""",
        ),
    )
    val EXCEPTIONS: List<String> = listOf(
        """\b(bill|legislation|resolution|amendment|act|measure|law|proposal|study|research|trial|survey|conference|summit|event|tournament|race|team|program|programme)s? (that |which )?(was |is |were |are |being |been |has been )?(co-?)?sponsored by\b""",
        """\b(projet|proposition|loi|texte|tournoi|[ée]v[ée]nement|[ée]tude|[ée]quipe|course|colloque|conf[ée]rence|programme)s? (de loi )?(\w+ ){0,3}(sponsoris|parrain)[ée]e?s? par\b""",
        """\b(gesetz|gesetzentwurf|turnier|studie|veranstaltung|konferenz|team|mannschaft|projekt|programm)\w* (wird |wurde |ist )?(\w+ ){0,3}gesponsert (von|durch)\b""",
        """\b(ley|proyecto|torneo|evento|estudio|equipo|congreso|conferencia|programa|campeonato|lei|projeto|torneio|estudo|equipe|time|congresso|confer[êe]ncia)s? (de (ley|lei) )?(\w+ ){0,3}patrocinad[oa]s? (por|pel[oa])\b""",
    )
}
