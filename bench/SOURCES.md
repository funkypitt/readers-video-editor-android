# Recordings of the bench

Public-domain readings from LibriVox, on archive.org. Never a personal recording (CHANTIER.md §0).
`bench/run.py` keeps the first seven minutes of each, as 16 kHz mono (`.media/<name>.pcm`, not in git).

| name | language | text | address |
|---|---|---|---|
| fr1 | French | Daudet, *Lettres de mon moulin*, 1 « Installation » | https://archive.org/download/lettres_de_mon_moulin_naf_0901_librivox/lettresdemonmoulin_01_daudet_64kb.mp3 |
| fr2 | French | Maupassant, *Contes de la bécasse*, 3 « La folle » | https://archive.org/download/les_contes_de_la_becasse_0809_librivox/lescontesdelabecasse_03_maupassant_64kb.mp3 |
| en1 | English | Conan Doyle, *The Adventures of Sherlock Holmes*, 5 « The Five Orange Pips » | https://archive.org/download/adventures_sherlockholmes_1007_librivox/adventuresherlockholmes_05_doyle_64kb.mp3 |
| en2 | English | Grahame, *The Wind in the Willows*, 1 « The River Bank » | https://archive.org/download/wind_willows_1202_librivox/windinthewillows4_01_grahame_64kb.mp3 |

The model is the phone's: https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-small-q5_1.bin
(`.models/`, not in git); the voice detector is the speech module's asset.
