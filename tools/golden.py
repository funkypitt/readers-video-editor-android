#!/usr/bin/env python3
"""Golden values for the cutting method, made by the desktop app itself.

The desktop (readers-video-editor) is the reference: this script imports its real functions,
runs them on a synthetic voice and on hand-made cases, and writes each function's inputs and
outputs to app/src/test/resources/golden/. CutParityTest then asks the Kotlin port for the same
numbers, to the millisecond.

    ~/.venvs/readers-video/bin/python tools/golden.py

The voice is made with espeak-ng: never a personal recording. The sound is handed to the desktop
functions as float64 (the 16-bit samples / 32768, the same values its float32 reading gives) so
that both sides compute in double precision.
"""
import json
import os
import subprocess
import sys
import tempfile
from pathlib import Path

import numpy as np

os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")
DESKTOP = Path(os.environ.get("RVE_DESKTOP", os.path.expanduser("~/code/readers-video-editor")))
sys.path.insert(0, str(DESKTOP))
import readers_video_editor as rve  # noqa: E402
import soundfile  # noqa: E402

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "app/src/test/resources/golden"
SR = 16000

PHRASES = [
    ("fr", "Bonjour à tous, et bienvenue dans cette courte démonstration."),
    ("fr", "Nous allons couper une vidéo en surlignant son texte."),
    ("en", "The words are placed on the moments where the voice speaks."),
    ("en", "Is that clear? Good, then let us go on."),
    ("fr", "Voilà : une phrase, puis une autre ; et enfin la dernière !"),
    ("en", "Thank you for listening, and goodbye."),
]
# Silence before the first phrase, between each two, and after the last.
GAPS = [0.6, 0.3, 2.4, 0.9, 3.0, 0.5, 1.2]


def say(lang, text):
    with tempfile.TemporaryDirectory() as d:
        wav = Path(d) / "s.wav"
        subprocess.run(["espeak-ng", "-v", lang, "-s", "165", "-w", str(wav), text], check=True)
        raw = subprocess.run(["ffmpeg", "-v", "error", "-i", str(wav), "-ar", str(SR), "-ac", "1", "-f", "s16le", "-"],
                             check=True, capture_output=True).stdout
    return np.frombuffer(raw, dtype="<i2").astype(np.float64)


def make_voice():
    parts, cues, t = [], [], 0.0
    for k, (lang, text) in enumerate(PHRASES):
        gap = np.zeros(int(GAPS[k] * SR))
        parts.append(gap)
        t += len(gap) / SR
        s = say(lang, text)
        parts.append(s)
        cues.append([round(t, 3), round(t + len(s) / SR, 3), text])
        t += len(s) / SR
    parts.append(np.zeros(int(GAPS[-1] * SR)))
    x = np.concatenate(parts)
    # A low, steady hiss, as any microphone has: pure digital silence would make every quiet
    # point a tie. Seeded, so the file is the same at every run.
    x = x + np.random.default_rng(7).normal(0, 25, len(x))
    s16 = np.clip(np.round(x), -32768, 32767).astype("<i2")
    return s16, cues


class FakeSoundFile:
    """What compute_cuts reads through soundfile.SoundFile, served from the float64 samples."""

    def __init__(self, x):
        self.x, self.samplerate, self.frames, self.pos = x, SR, len(x), 0

    def seek(self, pos):
        self.pos = pos

    def read(self, n, dtype="float32", always_2d=False):
        out = self.x[self.pos:self.pos + n]
        self.pos += len(out)
        return out.reshape(-1, 1) if always_2d else out

    def close(self):
        pass


def tok(tokens):
    return [[t[0], t[1], t[2], t[3]] for t in tokens]


def write(name, data):
    (OUT / name).write_text(json.dumps(data, ensure_ascii=False, indent=1), encoding="utf-8")


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    s16, cues = make_voice()
    (OUT / "voice.pcm").write_bytes(s16.tobytes())
    x = s16.astype(np.float64) / 32768.0
    duration = len(x) / SR

    # The desktop reads its sound through read_wav and soundfile.SoundFile: both are handed the
    # same float64 samples here.
    rve.read_wav = lambda path: (x, SR)
    marker = Path(tempfile.mkstemp(suffix=".wav")[1])
    original_sf = soundfile.SoundFile
    soundfile.SoundFile = lambda p, *a, **k: FakeSoundFile(x) if str(p) == str(marker) else original_sf(p, *a, **k)

    write("meta.json", {"rate": SR, "duration": duration, "cues": cues,
                        "made_with": "readers-video-editor " + rve.VERSION, "numpy": np.__version__})

    # speech_moments: the whole file, and each phrase on its own.
    cases = [{"a": 0, "b": len(x)}]
    for c in cues:
        cases.append({"a": int(c[0] * SR), "b": int(c[1] * SR)})
    cases.append({"a": int(1.0 * SR), "b": int(1.03 * SR)})       # too short: under five frames
    for case in cases:
        case["out"] = [[a, b] for a, b in rve.speech_moments(x[case["a"]:case["b"]], SR)]
    write("speech_moments.json", cases)

    # words_of and _strength
    texts = [p[1] for p in PHRASES] + [
        "« Bonjour », dit-il .", "— Oui ? Non !", "l'eau, 3,5 km… ensuite", "¿Qué tal? ¡Bien!",
        "   ", ") seul au début", "fin entre guillemets.»", "a b c", "x²  ½ Ⅻ", "« »",
    ]
    write("words_of.json", [{"text": t, "out": rve.words_of(t),
                             "strength": [rve._strength(w) for w in rve.words_of(t)]} for t in texts])

    # spread_words: each phrase's words on its measured moments, then hand-made moments.
    cases = []
    for c in cues:
        a, b = int(c[0] * SR), int(c[1] * SR)
        moments = [[c[0] + m0, c[0] + m1] for m0, m1 in rve.speech_moments(x[a:b], SR)]
        cases.append({"words": rve.words_of(c[2]), "moments": moments})
    cases.append({"words": rve.words_of("Un. Deux, trois. Quatre ! Cinq six sept ; huit."),
                  "moments": [[0.0, 0.5], [0.9, 1.6], [1.62, 1.9], [2.5, 3.4], [3.41, 3.8], [4.6, 5.0]]})
    cases.append({"words": rve.words_of("une seule phrase sans ponctuation du tout"), "moments": [[1.0, 1.0], [2.0, 4.0]]})
    cases.append({"words": ["seul"], "moments": [[0.0, 0.2]]})
    cases.append({"words": [], "moments": [[0.0, 1.0]]})
    for case in cases:
        case["out"] = [[w, d, f] for w, d, f in rve.spread_words(case["words"], case["moments"])]
    write("spread_words.json", cases)

    # tokens_from_srt: the phrases as they are, and loosened as whisper's segments often are.
    loose = [[max(0.0, a - 0.2), min(duration, b + 0.3), t] for a, b, t in cues]
    srt_cases = []
    for cs in (cues, loose):
        srt_cases.append({"cues": cs, "duration": duration,
                          "out": tok(rve.tokens_from_srt([tuple(c) for c in cs], str(marker), duration))})
    write("tokens_from_srt.json", srt_cases)

    # tokens_from_words: words placed by the srt path, then hand-made oddities.
    def words_from(tokens):
        return [[t[0], t[1], t[2], t[3]] for t in tokens if t[0] is not None]

    cases = [
        {"words": words_from(srt_cases[0]["out"]), "duration": duration},
        {"words": [["a", 0.1, 0.4, 0], ["b", 0.35, 0.3, 0], ["c", 0.2, 0.9, 0], ["d", 3.5, 3.9, 1],
                   ["e", 3.9, 3.9, 1], ["f", 9.0, 12.0, 2]], "duration": 11.0},
        {"words": [["seul", 2.5, 3.0, 0]], "duration": 3.1},
        {"words": [["seul", 0.0, 1.0, 0]], "duration": 6.0},
        {"words": [["x", 0.25, 0.5, 0], ["y", 0.6, 0.7, 0]], "duration": 0.0},
    ]
    for case in cases:
        case["out"] = tok(rve.tokens_from_words([list(w) for w in case["words"]], case["duration"]))
    write("tokens_from_words.json", cases)

    # repair_word_timings
    cases = [
        [["un", 0.0, 0.3, 0], ["long", 0.3, 6.0, 0], ["mot", 6.1, 6.4, 0]],
        [["un", 0.0, 0.3, 0], ["deux", 0.3, 0.6, 0], ["étiré", 0.7, 9.0, 0], ["loin", 12.0, 12.3, 0]],
        [["seul", 0.0, 8.0, 1]],
        [["a", 0.0, 7.0, 2], ["b", 10.0, 10.2, 2], ["c", 10.2, 10.5, 2], ["d", 13.0, 20.0, 2]],
        [["court", 0.0, 0.4, 3], ["dernier", 0.5, 5.6, 3]],
    ]
    write("repair_word_timings.json", [{"words": c, "out": rve.repair_word_timings([list(w) for w in c])} for c in cases])

    # piece_bounds: twenty minutes made of the voice again and again.
    long = np.tile(x, int(np.ceil(20 * 60 * SR / len(x))))[:20 * 60 * SR]
    # Not written out (38 MB): the test makes it again by repeating voice.pcm the same way.
    write("piece_bounds.json", [
        {"piece": 300.0, "search": 20.0, "out": [int(v) for v in rve.piece_bounds(long, SR, 300.0, 20.0)]},
        {"piece": 600.0, "search": 20.0, "out": [int(v) for v in rve.piece_bounds(long, SR, 600.0, 20.0)]},
        {"piece": 300.0, "search": 20.0, "frames": 400 * SR,
         "out": [int(v) for v in rve.piece_bounds(long[:400 * SR], SR, 300.0, 20.0)]},
    ])

    # quiet_point
    sf = FakeSoundFile(x)
    cases = []
    for c in cues:
        a, b = c[0], c[1]
        for lo, hi, aim in [(a - 0.5, a + 0.2, a - 0.1), (b - 0.3, b + 0.6, b + 0.2), (a, b, (a + b) / 2),
                            (a + 0.3, a + 0.31, a), (max(0, a - 1.4), a, a - 0.7)]:
            cases.append({"a": lo, "b": hi, "aim": aim, "out": rve.quiet_point(sf, lo, hi, aim)})
    cases.append({"a": 0.0, "b": 0.02, "aim": 0.5, "out": rve.quiet_point(sf, 0.0, 0.02, 0.5)})
    cases.append({"a": duration - 0.2, "b": duration + 0.5, "aim": duration, "out": rve.quiet_point(sf, duration - 0.2, duration + 0.5, duration)})
    write("quiet_point.json", cases)

    # clean_ranges and complement
    cases = []
    for ranges, n in [([[3, 5], [1, 2], [9, 7], [6, 6], [20, 30]], 25), ([], 5), ([[0, 0]], 1), ([[2, 4], [4, 8], [11, 12]], 12),
                      ([[-3, 2], [5, 99]], 10)]:
        clean = rve.clean_ranges(ranges, n)
        cases.append({"ranges": ranges, "n": n, "clean": [list(r) for r in clean], "complement": [list(r) for r in rve.complement(clean, n)]})
    write("clean_ranges.json", cases)

    # compute_cuts
    by_words = rve.tokens_from_words([list(w) for w in words_from(srt_cases[0]["out"])], duration)
    sets = {"srt": (srt_cases[0]["out"], True), "srt_loose": (srt_cases[1]["out"], True), "words": (tok(by_words), False)}
    cases = []
    for name, (tokens, estimated) in sets.items():
        n = len(tokens)
        word_idx = [i for i, t in enumerate(tokens) if t[0] is not None]
        ends = [i for i in word_idx if rve._strength(tokens[i][0]) == 2]
        sentence_ranges = []
        start = word_idx[0]
        for e in ends:
            sentence_ranges.append([start, e])
            nxt = [i for i in word_idx if i > e]
            if nxt:
                start = nxt[0]
        selections = [
            [[0, n - 1]],
            [sentence_ranges[0]],
            [sentence_ranges[1], sentence_ranges[3]],
            [sentence_ranges[2], sentence_ranges[3]],           # two sentences back to back
            [[sentence_ranges[1][0] + 2, sentence_ranges[1][0] + 4]],   # a few words mid-sentence
            [[sentence_ranges[0][0], sentence_ranges[0][0]]],   # one word
            [[n - 1, n - 1]],
            [[0, 0], [n - 1, n - 1]],
            [sentence_ranges[-1]],
            [[w, w] for w in word_idx[5:9]],                  # neighbouring single words
        ]
        for ranges in selections:
            for fade in (0.0, 0.5, 1.5):
                for inverse in (False, True):
                    cuts = rve.compute_cuts(str(marker), [list(t) for t in tokens], ranges, fade, duration,
                                            inverse=inverse, estimated=estimated)
                    cases.append({"tokens": name, "ranges": ranges, "fade": fade, "inverse": inverse,
                                  "estimated": estimated, "out": cuts})
    write("compute_cuts.json", {"tokens": {k: v[0] for k, v in sets.items()}, "cases": cases})

    soundfile.SoundFile = original_sf
    marker.unlink()
    print(f"golden values written to {OUT.relative_to(ROOT)} ({duration:.1f} s of voice, {len(cases)} compute_cuts cases)")


if __name__ == "__main__":
    main()
