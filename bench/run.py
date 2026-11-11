#!/usr/bin/env python3
"""The bench: the phone's chain against the desktop's, on the desktop (CHANTIER.md §11.3).

    bench/build.sh                                      # the twin of the phone's whisper
    ~/.venvs/readers-video/bin/python bench/run.py      # → bench/RAPPORT.md

For each recording of bench/SOURCES.md (16 kHz PCM in bench/.media):

  desktop   readers_video_editor.transcribe (faster-whisper small, words timed one by one)
            → tokens_from_words → compute_cuts(estimated=False)                 = the reference
  phone A   phone_whisper (the twin of jni.c: same whisper.cpp, model, parameters, pieces of
            5 min, prompts) → phrases → tokens_from_srt (words spread over the voice)
            → compute_cuts(estimated=True)                                       = the app today
  phone B   the same, with whisper's token timestamps → words → repair_word_timings
            → tokens_from_words → compute_cuts(estimated=False)                  = the J7 candidate

The phone's cutting method is called here in its desktop form: CutParityTest proves the Kotlin
port gives the same numbers to 1e-9 s, so the difference measured is the transcription's alone.
The desktop is a reference, not the truth: its own word times are off by tens of milliseconds.
"""
import difflib
import json
import os
import random
import re
import statistics
import subprocess
import sys
import time
from pathlib import Path

import numpy as np

os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")
HERE = Path(__file__).resolve().parent
DESKTOP = Path(os.environ.get("RVE_DESKTOP", os.path.expanduser("~/code/readers-video-editor")))
sys.path.insert(0, str(DESKTOP))
import readers_video_editor as rve  # noqa: E402
import soundfile  # noqa: E402

SR = 16000
MEDIA, WORK = HERE / ".media", HERE / ".work"
MARK = str(WORK / "marker.wav")   # an existing path: compute_cuts reads the sound only if its file exists
MODEL = HERE / ".models/ggml-small-q5_1.bin"
VAD = HERE / "../speech/src/main/assets/ggml-silero-v5.1.2.bin"
TWIN = HERE / ".build/phone_whisper"
RECORDINGS = [("fr1", "fr"), ("fr2", "fr"), ("en1", "en"), ("en2", "en")]
THREADS = int(os.environ.get("BENCH_THREADS", "8"))

# readers-speech Prompts.STYLE / forPiece / stutters, as the phone builds them.
STYLE = {
    "en": "Hello. This is a careful transcript, with full sentences, commas and full stops.",
    "fr": "Bonjour. Voici une transcription soignée, avec des phrases complètes, des virgules et des points.",
}


def stutters(text):
    sentences = [s.strip().lower() for s in re.split(r"(?<=[.!?…])\s+", text)]
    sentences = [s for s in sentences if len(s) > 8]
    return len(sentences) >= 2 and sentences[-1] in sentences[:-1]


def for_piece(language, previous):
    tail = previous if len(previous) <= 240 else previous[-240:].split(" ", 1)[-1]
    parts = [STYLE.get(language, ""), "" if stutters(tail) else tail.strip()]
    return " ".join(p for p in parts if p.strip())


class FakeSoundFile:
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


def cached(path, make):
    if path.exists():
        return json.loads(path.read_text())
    data = make()
    path.write_text(json.dumps(data, ensure_ascii=False))
    return data


# ---------------------------------------------------------------------------------------------

def desktop_words(name, language, x):
    def make():
        t = time.time()
        words, lang = rve.transcribe(MARK, language, "small", len(x) / SR, lambda f: None, lambda: False)
        return {"words": words, "language": lang, "seconds": time.time() - t}
    return cached(WORK / f"{name}.desktop.json", make)


def phone_pieces(name, language, x, tokens):
    """The twin over the phone's pieces, in order, each prompted as the phone prompts it."""
    def make():
        bounds = [int(b) for b in rve.piece_bounds(x, SR, 300.0, 20.0)]
        pieces, previous, seconds = [], [], 0.0
        for k, (a, b) in enumerate(zip(bounds, bounds[1:])):
            prompt = STYLE.get(language, "") if not previous else for_piece(language, " ".join(s["text"].strip() for s in previous[-12:]))
            pf = WORK / f"{name}.prompt"
            pf.write_text(prompt)
            out = subprocess.run([str(TWIN), str(MODEL), str(VAD), language, str(pf), str(MEDIA / f"{name}.pcm"),
                                  str(a), str(b), str(THREADS), "1" if tokens else "0"],
                                 check=True, capture_output=True, text=True).stdout
            piece = json.loads(out)
            seconds += piece["seconds"]
            pieces.append(piece)
            previous = piece["segments"]
        return {"bounds": bounds, "pieces": pieces, "seconds": seconds}
    return cached(WORK / f"{name}.phone{'-tokens' if tokens else ''}.json", make)


def words_from_tokens(phone):
    """Whisper's tokens → words: a token that starts with a space opens a word, the rest join it;
    marks join the word before; times are the mapped token times (ms → s)."""
    words, k = [], -1
    for piece in phone["pieces"]:
        for seg in piece["segments"]:
            k += 1
            opened = False
            for t in seg.get("tokens", []):
                text = t["text"]
                if t["special"] or text.startswith("[_") or text.startswith("<|"):
                    continue
                bare = text.strip()
                if not bare:
                    continue
                glue = opened and (not text.startswith(" ") or not any(c.isalnum() for c in bare)
                                   or bare[0] in "'’-" or words[-1][0][-1] in "'’")
                if glue:
                    words[-1][0] += bare if not text.startswith(" ") or bare[0] in "'’-" else " " + bare
                    words[-1][2] = t["t1"] / 1000
                else:
                    words.append([bare, t["t0"] / 1000, t["t1"] / 1000, k])
                    opened = True
    return words


def cues_of(phone):
    return [(s["t0"] / 1000, s["t1"] / 1000, s["text"].strip()) for p in phone["pieces"] for s in p["segments"] if s["text"].strip()]


# ---------------------------------------------------------------------------------------------

def norm(w):
    return re.sub(r"[^\w]", "", w.lower())


def matched(ref_tokens, other_tokens):
    """Index pairs (ref, other) of the word tokens both chains wrote the same."""
    ri = [i for i, t in enumerate(ref_tokens) if t[0] is not None]
    oi = [i for i, t in enumerate(other_tokens) if t[0] is not None]
    a = [norm(ref_tokens[i][0]) for i in ri]
    b = [norm(other_tokens[i][0]) for i in oi]
    pairs = []
    for blk in difflib.SequenceMatcher(None, a, b, autojunk=False).get_matching_blocks():
        for k in range(blk.size):
            if a[blk.a + k]:
                pairs.append((ri[blk.a + k], oi[blk.b + k]))
    return pairs, len(ri)


def edge_of_sentence(tokens, i):
    """A word that ends a sentence or starts one."""
    if rve._strength(tokens[i][0]) == 2:
        return True
    j = i - 1
    while j >= 0 and tokens[j][0] is None:
        j -= 1
    return j < 0 or rve._strength(tokens[j][0]) == 2


def stats(values):
    v = sorted(abs(x) for x in values)
    if not v:
        return {"n": 0}
    p90 = v[min(len(v) - 1, int(round(0.9 * (len(v) - 1))))]
    return {"n": len(v), "median_ms": round(statistics.median(v) * 1000), "p90_ms": round(p90 * 1000),
            "under50": round(100 * sum(x < 0.05 for x in v) / len(v)), "under150": round(100 * sum(x < 0.15 for x in v) / len(v))}


def selections(ref, pairs, seed):
    """30 whole sentences and 30 passages of 3–6 words inside a sentence, on words both chains
    hold, drawn with a seed: the same selections at every run."""
    have = dict(pairs)
    words = [i for i, t in enumerate(ref) if t[0] is not None]
    sentences, cur = [], []
    for i in words:
        cur.append(i)
        if rve._strength(ref[i][0]) == 2:
            sentences.append(cur); cur = []
    rnd = random.Random(seed)
    whole = [s for s in sentences if s[0] in have and s[-1] in have and len(s) >= 3]
    rnd.shuffle(whole)
    inner = []
    for s in sentences:
        for n in (3, 4, 5, 6):
            for k in range(1, len(s) - n):
                a, b = s[k], s[k + n - 1]
                if a in have and b in have and not edge_of_sentence(ref, a) and not edge_of_sentence(ref, b):
                    inner.append((a, b))
    rnd.shuffle(inner)
    return [(s[0], s[-1]) for s in whole[:30]], inner[:30]


def cut_edges(tokens, i, j, estimated, duration):
    cuts = rve.compute_cuts(MARK, [list(t) for t in tokens], [[i, j]], 0.5, duration, estimated=estimated)
    return (cuts[0]["d"], cuts[-1]["f"]) if cuts else None


# ---------------------------------------------------------------------------------------------

def main():
    WORK.mkdir(exist_ok=True)
    Path(MARK).touch()
    original_sf = soundfile.SoundFile
    results = {}
    for name, language in RECORDINGS:
        x = np.fromfile(MEDIA / f"{name}.pcm", dtype="<i2").astype(np.float64) / 32768.0
        duration = len(x) / SR
        rve.read_wav = lambda path, x=x: (x, SR)
        soundfile.SoundFile = lambda p, *a, x=x, **k: FakeSoundFile(x) if str(p) == MARK else original_sf(p, *a, **k)
        print(f"{name}: desktop…", flush=True)
        desk = desktop_words(name, language, x)
        print(f"{name}: phone…", flush=True)
        plain = phone_pieces(name, language, x, tokens=False)
        timed = phone_pieces(name, language, x, tokens=True)
        ref = rve.tokens_from_words([list(w) for w in desk["words"]], duration)
        a_tokens = rve.tokens_from_srt(cues_of(timed), MARK, duration)
        b_tokens = rve.tokens_from_words(rve.repair_word_timings(words_from_tokens(timed)), duration)
        same_text = [s["text"] for p in plain["pieces"] for s in p["segments"]] == [s["text"] for p in timed["pieces"] for s in p["segments"]]
        r = {"duration": duration, "words_desktop": sum(t[0] is not None for t in ref),
             "seconds": {"desktop": desk["seconds"], "phone": plain["seconds"], "phone_tokens": timed["seconds"]},
             "token_times_change_text": not same_text}
        for label, tokens, estimated in (("A", a_tokens, True), ("B", b_tokens, False)):
            pairs, n_ref = matched(ref, tokens)
            starts = {"edge": [], "inner": []}
            ends = {"edge": [], "inner": []}
            for i, j in pairs:
                kind = "edge" if edge_of_sentence(ref, i) else "inner"
                starts[kind].append(tokens[j][1] - ref[i][1])
                ends[kind].append(tokens[j][2] - ref[i][2])
            whole, inner = selections(ref, pairs, seed=7)
            have = dict(pairs)
            cut_d = {"sentence": [], "inner": []}
            for kind, sel in (("sentence", whole), ("inner", inner)):
                for i, j in sel:
                    e_ref = cut_edges(ref, i, j, False, duration)
                    e_oth = cut_edges(tokens, have[i], have[j], estimated, duration)
                    if e_ref and e_oth:
                        cut_d[kind] += [e_oth[0] - e_ref[0], e_oth[1] - e_ref[1]]
            r[label] = {"matched": round(100 * len(pairs) / max(1, n_ref)),
                        "word_start": {k: stats(v) for k, v in starts.items()},
                        "word_end": {k: stats(v) for k, v in ends.items()},
                        "cuts": {k: stats(v) for k, v in cut_d.items()}}
        # The quiet point's reach around an estimated edge (ESTIMATED_PLAY), on method A.
        pairs, _ = matched(ref, a_tokens)
        have = dict(pairs)
        whole, inner = selections(ref, pairs, seed=7)
        sweep = {}
        for play in (0.0, 0.15, 0.25, 0.35, 0.5):
            rve.ESTIMATED_PLAY = play
            d = []
            for i, j in whole + inner:
                e_ref = cut_edges(ref, i, j, False, duration)
                e_oth = cut_edges(a_tokens, have[i], have[j], True, duration)
                if e_ref and e_oth:
                    d += [e_oth[0] - e_ref[0], e_oth[1] - e_ref[1]]
            sweep[str(play)] = stats(d)
        rve.ESTIMATED_PLAY = 0.25
        r["estimated_play"] = sweep
        results[name] = r
        print(json.dumps({k: r[k] for k in ("A", "B")}, ensure_ascii=False)[:400], flush=True)
    soundfile.SoundFile = original_sf
    (WORK / "results.json").write_text(json.dumps(results, ensure_ascii=False, indent=1))
    report(results)


def report(results):
    L = ["# Banc : la chaîne du téléphone contre celle du desktop", "",
         f"Écrit par `bench/run.py` le {time.strftime('%Y-%m-%d %H:%M')}. Enregistrements : `bench/SOURCES.md` "
         "(lectures LibriVox du domaine public, 7 min au plus chacune). Référence : la chaîne du desktop "
         "(faster-whisper small, mots chronométrés un à un) — une référence, pas la vérité.", "",
         "- **A** = l'app aujourd'hui : phrases de whisper.cpp, mots répartis sur les moments de voix, coupes `estimated`.",
         "- **B** = candidat J7 : temps des jetons de whisper.cpp (remis sur la ligne du fichier malgré la VAD), mots → `repair_word_timings`.", "",
         "Écarts en valeur absolue, en millisecondes : médiane / 90ᵉ centile ; « <50 » et « <150 » = part des écarts sous 50 et 150 ms.", ""]

    def row(s):
        return f"{s.get('median_ms', '–')} / {s.get('p90_ms', '–')} | {s.get('under50', '–')} % | {s.get('under150', '–')} %" if s.get("n") else "– | – | –"

    pooled = {m: {"start_edge": [], "start_inner": [], "cut_sentence": [], "cut_inner": []} for m in "AB"}
    for name, r in results.items():
        L += [f"## {name} ({r['duration']:.0f} s, {r['words_desktop']} mots)", "",
              f"Temps de transcription sur le poste : desktop {r['seconds']['desktop']:.0f} s ; jumeau du téléphone "
              f"{r['seconds']['phone']:.0f} s sans les temps des jetons, {r['seconds']['phone_tokens']:.0f} s avec "
              f"(**{100 * (r['seconds']['phone_tokens'] / max(0.1, r['seconds']['phone']) - 1):+.0f} %**)"
              + (" ; le texte change avec les temps des jetons." if r["token_times_change_text"] else " ; texte identique avec ou sans."), "",
              "| | A | B |", "|---|---|---|",
              f"| mots appariés | {r['A']['matched']} % | {r['B']['matched']} % |"]
        for lab, path in (("début de mot, bord de phrase", ("word_start", "edge")), ("début de mot, milieu de phrase", ("word_start", "inner")),
                          ("fin de mot, bord de phrase", ("word_end", "edge")), ("fin de mot, milieu de phrase", ("word_end", "inner")),
                          ("coupe, phrases entières", ("cuts", "sentence")), ("coupe, passages en milieu de phrase", ("cuts", "inner"))):
            L.append(f"| {lab} | {row(r['A'][path[0]][path[1]])} | {row(r['B'][path[0]][path[1]])} |")
        L += ["", "Portée du point calme autour d'une borne estimée (A, toutes coupes) : " +
              " ; ".join(f"{k} s → {v.get('median_ms')} / {v.get('p90_ms')} ms" for k, v in r["estimated_play"].items()), ""]
    L.append("Les cellules d'un tableau : médiane / 90ᵉ centile (ms) | < 50 ms | < 150 ms.")
    (HERE / "RAPPORT.md").write_text("\n".join(L) + "\n")
    print("bench/RAPPORT.md written")


if __name__ == "__main__":
    main()
