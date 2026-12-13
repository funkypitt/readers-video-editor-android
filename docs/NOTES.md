# Reader's Video Editor (Android) — notes

What was decided by measuring, and how to measure again. The plan and the log of the work are in
`CHANTIER.md`.

## The cutting method is the desktop's

`cut/` is a port of `readers-video-editor/readers_video_editor.py`, function by function.
`tools/golden.py` runs the desktop's own functions on a synthetic voice and writes their inputs
and outputs to `app/src/test/resources/golden/`; `CutParityTest` asks the port for the same
numbers: they agree to 1e-9 s. Three traps met on the way: Python's `round(x, 3)` (done here with
`BigDecimal`, HALF_EVEN), `numpy.percentile`'s own order of operations, and the **no-break space**
(` `) by which the desktop ties a lone punctuation mark to its word — invisible in its source.

## Word times: spread over the voice, not whisper's token times (2026-11-11)

whisper.cpp, as the speech module calls it, gives phrases with their times. The page needs
words. Two ways were measured against the desktop (faster-whisper, words timed one by one), on
four public-domain readings of 6 to 7 minutes (`bench/SOURCES.md`, `bench/RAPPORT.md`):

- **A — spread** (the desktop's method for subtitles): the words of a phrase spread over the
  moments the voice speaks in it; cuts look for quiet on both sides of an edge (`estimated`).
- **B — token times**: `token_timestamps` in whisper.cpp, read back with
  `whisper_full_get_token_t0/t1` (which undo the voice detection's cuts), tokens joined into words.

B is **worse on words** on every recording (e.g. start of a mid-sentence word, median 130 ms
against 88 ms; at the edges of sentences up to twice as far), worse on whole-sentence cuts, a
little better on cuts in the middle of a sentence (median about −25 % on three recordings of
four, never the third asked for), and costs **up to +46 %** of transcription time. A stays.
The speech module was not changed.

## `ESTIMATED_PLAY` = 0.15 s (the desktop has 0.25 s)

How far a cut looks for quiet around an edge whose word times were spread. Swept on the bench
(method A, 60 cuts per recording: 30 whole sentences, 30 passages inside a sentence):

| reach | fr1 | fr2 | en1 | en2 |
|---|---|---|---|---|
| 0 s | 102 / 510 | 106 / 390 | 175 / 440 | 140 / 380 |
| **0.15 s** | **110 / 521** | **125 / 370** | **176 / 390** | **164 / 440** |
| 0.25 s (desktop) | 121 / 641 | 148 / 400 | 202 / 443 | 170 / 495 |
| 0.5 s | 159 / 719 | 177 / 510 | 245 / 558 | 205 / 553 |

(distance to the desktop's cut, ms: median / 90th percentile.) 0.15 s beats 0.25 s on all eight
figures; 0 s has a slightly better median but its 90th percentile is no better, and it keeps no
margin against a word placed too early or too late. `CutParityTest` passes the desktop's 0.25 s.

What the bench says plainly: **a cut in the middle of a sentence lands on average 150 to 200 ms
from where the desktop would put it, and one in ten more than 0.4 s away.** Cutting by whole
sentences is the reliable use; the description of the app should say so.

Not swept yet (CHANTIER.md §11.3): the spreading weights, the size of the pieces, the voice
detector's margin.

## Running the bench

    bench/build.sh                                   # the twin of the phone's whisper (jni.c)
    # recordings and model: see bench/SOURCES.md (bench/.media, bench/.models)
    ~/.venvs/readers-video/bin/python bench/run.py   # → bench/RAPPORT.md

Results are cached in `bench/.work/`; delete a file there to run that part again.

## Fetching (private build)

yt-dlp is kept up to date three ways, as in Reader's Podcasts but tighter: at most once a day
before a fetch (the date is written only after a real success), once more and a second try when
a site turns the fetch away, and by hand in the settings (« bring it up to date »). While it
updates, the screen and the notification say so. Why daily: the copy the library ships with
(2025.11.12 in youtubedl-android 0.18.1) is turned away by YouTube with *warnings* — « n challenge
solving failed », « older than 90 days » — that read like a missing format, not a refusal. No
ffmpeg: a site's file with picture and sound when it is 720p or more, otherwise the H.264 picture
(≤ 1080p) and the AAC sound fetched apart and joined by `MediaMuxer` (`net/Mux.kt`).

## The language spoken: found by listening, checked when chosen (2026-11-11)

A new project starts with no language: before the first piece, `Language.detect` (readers-speech)
looks at up to nine places, keeps the three where Silero hears the most speech and averages
whisper's guesses; the language found is told to whisper for every piece. Neither the phone's
language nor the last one chosen any more: both sent English videos to be transcribed as French
by whoever did not look twice — and whisper then writes a fluent translation, not an error.
A language chosen by hand is checked on the same passages: when detection is sure (≥ 0.7) and
gives the chosen one almost no chance (< 0.1), the work stops and asks (« Langue entendue :
français. Langue choisie : anglais. »), with one row for each. The start button names the language.

On the emulator (x86, model « normal »): 14 s for the detection of a 2½-minute video; 40 s of
chords then English → en 0.999; French with English chosen → fr 0.998, question asked.

## Cut parity with desktop 1.13–1.17 (2026-12-13)

`cut/` now carries the desktop's room-floor and two-pen advances:
- `Speech.voiceThreshold`: 12 dB above the 10th-percentile 10 ms room floor (clamped between 3 %
  and 25 % of the 95th percentile), streamed over `Sound` without loading the whole waveform.
- `Cuts.cutPoint` & `Cuts.roomFloor`: 10 ms smoothed dB search with `CUT_PULL = 15.0` dB/s towards
  the aimed margin, `CUT_FLOOR_ROOM = 4.0` dB silence floor, and a `CUT_KEPT_SILENCE = 0.20` s
  sliding max-then-min closing inside kept words so plosive closures never clip word endings.
- `C.SOUND_FADE = 0.03` s straight cuts for every removal (including two-pen `STRUCK` strike-out
  inside kept passages), with optional `C.PASSAGE_FADE = 0.5` s fade-to-black only between separate
  kept passages.
- Punctuated vs unpunctuated subtitle sentence detection (`SRT_SENTENCE_WORDS = 60`), `Tokens.breathe`
  (900-char paragraph breath synthesis), `.srt` / `.vtt` import (`Tokens.readSrt`), and CJK word
  splitting (`Spread.wordsOf`).
- Verified across 246 `compute_cuts` cases + `cut_point` + `voice_threshold` + `tokens_from_srt`
  in `CutParityTest` (`tools/golden.py` against `readers-video-editor 1.17.0`).
