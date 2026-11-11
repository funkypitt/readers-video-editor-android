# Banc : la chaîne du téléphone contre celle du desktop

Écrit par `bench/run.py` le 2026-11-11 09:35. Enregistrements : `bench/SOURCES.md` (lectures LibriVox du domaine public, 7 min au plus chacune). Référence : la chaîne du desktop (faster-whisper small, mots chronométrés un à un) — une référence, pas la vérité.

- **A** = l'app aujourd'hui : phrases de whisper.cpp, mots répartis sur les moments de voix, coupes `estimated`.
- **B** = candidat J7 : temps des jetons de whisper.cpp (remis sur la ligne du fichier malgré la VAD), mots → `repair_word_timings`.

Écarts en valeur absolue, en millisecondes : médiane / 90ᵉ centile ; « <50 » et « <150 » = part des écarts sous 50 et 150 ms.

## fr1 (344 s, 1027 mots)

Temps de transcription sur le poste : desktop 33 s ; jumeau du téléphone 31 s sans les temps des jetons, 31 s avec (**+1 %**) ; texte identique avec ou sans.

| | A | B |
|---|---|---|
| mots appariés | 94 % | 94 % |
| début de mot, bord de phrase | 90 / 390 | 29 % | 71 % | 220 / 550 | 6 % | 37 % |
| début de mot, milieu de phrase | 88 / 364 | 29 % | 71 % | 130 / 590 | 20 % | 53 % |
| fin de mot, bord de phrase | 60 / 180 | 40 % | 84 % | 260 / 1580 | 15 % | 40 % |
| fin de mot, milieu de phrase | 87 / 375 | 29 % | 70 % | 150 / 620 | 17 % | 48 % |
| coupe, phrases entières | 65 / 390 | 45 % | 72 % | 320 / 1220 | 7 % | 18 % |
| coupe, passages en milieu de phrase | 215 / 1465 | 13 % | 37 % | 160 / 1920 | 23 % | 47 % |

Portée du point calme autour d'une borne estimée (A, toutes coupes) : 0.0 s → 102 / 510 ms ; 0.15 s → 110 / 521 ms ; 0.25 s → 121 / 641 ms ; 0.35 s → 133 / 683 ms ; 0.5 s → 159 / 719 ms

## fr2 (420 s, 1010 mots)

Temps de transcription sur le poste : desktop 34 s ; jumeau du téléphone 39 s sans les temps des jetons, 40 s avec (**+2 %**) ; texte identique avec ou sans.

| | A | B |
|---|---|---|
| mots appariés | 93 % | 93 % |
| début de mot, bord de phrase | 130 / 410 | 22 % | 55 % | 280 / 950 | 12 % | 33 % |
| début de mot, milieu de phrase | 98 / 313 | 27 % | 68 % | 220 / 590 | 15 % | 37 % |
| fin de mot, bord de phrase | 80 / 234 | 27 % | 71 % | 305 / 1060 | 8 % | 25 % |
| fin de mot, milieu de phrase | 100 / 302 | 25 % | 67 % | 200 / 570 | 17 % | 42 % |
| coupe, phrases entières | 110 / 400 | 25 % | 62 % | 250 / 650 | 8 % | 32 % |
| coupe, passages en milieu de phrase | 174 / 370 | 12 % | 40 % | 130 / 480 | 17 % | 52 % |

Portée du point calme autour d'une borne estimée (A, toutes coupes) : 0.0 s → 106 / 390 ms ; 0.15 s → 125 / 370 ms ; 0.25 s → 148 / 400 ms ; 0.35 s → 160 / 468 ms ; 0.5 s → 177 / 510 ms

## en1 (420 s, 1050 mots)

Temps de transcription sur le poste : desktop 28 s ; jumeau du téléphone 36 s sans les temps des jetons, 40 s avec (**+10 %**) ; texte identique avec ou sans.

| | A | B |
|---|---|---|
| mots appariés | 98 % | 98 % |
| début de mot, bord de phrase | 180 / 390 | 14 % | 44 % | 370 / 800 | 6 % | 19 % |
| début de mot, milieu de phrase | 115 / 297 | 24 % | 61 % | 200 / 520 | 12 % | 38 % |
| fin de mot, bord de phrase | 151 / 600 | 20 % | 49 % | 415 / 1360 | 6 % | 24 % |
| fin de mot, milieu de phrase | 125 / 302 | 23 % | 58 % | 210 / 550 | 13 % | 39 % |
| coupe, phrases entières | 220 / 520 | 13 % | 35 % | 600 / 1040 | 3 % | 18 % |
| coupe, passages en milieu de phrase | 185 / 438 | 23 % | 38 % | 190 / 510 | 10 % | 45 % |

Portée du point calme autour d'une borne estimée (A, toutes coupes) : 0.0 s → 175 / 440 ms ; 0.15 s → 176 / 390 ms ; 0.25 s → 202 / 443 ms ; 0.35 s → 220 / 477 ms ; 0.5 s → 245 / 558 ms

## en2 (420 s, 1150 mots)

Temps de transcription sur le poste : desktop 36 s ; jumeau du téléphone 38 s sans les temps des jetons, 55 s avec (**+46 %**) ; texte identique avec ou sans.

| | A | B |
|---|---|---|
| mots appariés | 90 % | 90 % |
| début de mot, bord de phrase | 129 / 390 | 22 % | 57 % | 190 / 590 | 13 % | 42 % |
| début de mot, milieu de phrase | 141 / 410 | 19 % | 52 % | 170 / 470 | 18 % | 46 % |
| fin de mot, bord de phrase | 150 / 440 | 10 % | 48 % | 310 / 660 | 5 % | 18 % |
| fin de mot, milieu de phrase | 157 / 419 | 17 % | 49 % | 180 / 480 | 16 % | 45 % |
| coupe, phrases entières | 145 / 440 | 23 % | 52 % | 175 / 490 | 18 % | 45 % |
| coupe, passages en milieu de phrase | 203 / 497 | 17 % | 37 % | 145 / 370 | 15 % | 52 % |

Portée du point calme autour d'une borne estimée (A, toutes coupes) : 0.0 s → 140 / 380 ms ; 0.15 s → 164 / 440 ms ; 0.25 s → 170 / 495 ms ; 0.35 s → 180 / 475 ms ; 0.5 s → 205 / 553 ms

Les cellules d'un tableau : médiane / 90ᵉ centile (ms) | < 50 ms | < 150 ms.
