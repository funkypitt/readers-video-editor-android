// The phone's transcription, on the desktop: the twin of readers-speech's jni.c (fullTranscribe),
// built against the same vendored whisper.cpp, with the same parameters, so that the bench
// (bench/run.py) measures what the phone does — the arithmetic of x86 aside.
//
//   phone_whisper MODEL VAD|- LANGUAGE|- PROMPT_FILE|- PCM START END THREADS TOKENS > piece.json
//
// PCM: 16 kHz mono s16le; START/END: samples. LANGUAGE "-" lets whisper detect it. TOKENS 1:
// token timestamps too (what CHANTIER.md §7 / J7 measures). Times in the output are
// milliseconds from the start of the PCM file, read back as the phone does (segment times, and
// token times through whisper_full_get_token_t0/t1, which undo the voice detection's cuts).
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include "whisper.h"

static void quiet(enum ggml_log_level level, const char * text, void * user) { (void) level; (void) text; (void) user; }

static void json_string(const char * s) {
    putchar('"');
    for (const unsigned char * p = (const unsigned char *) s; *p; p++) {
        if (*p == '"' || *p == '\\') { putchar('\\'); putchar(*p); }
        else if (*p == '\n') fputs("\\n", stdout);
        else if (*p < 0x20) printf("\\u%04x", *p);
        else putchar(*p);
    }
    putchar('"');
}

static char * slurp(const char * path) {
    if (!strcmp(path, "-")) return NULL;
    FILE * f = fopen(path, "rb"); if (!f) return NULL;
    fseek(f, 0, SEEK_END); long n = ftell(f); fseek(f, 0, SEEK_SET);
    char * s = malloc(n + 1); size_t got = fread(s, 1, n, f); s[got] = 0; fclose(f);
    return s;
}

int main(int argc, char ** argv) {
    if (argc < 10) { fprintf(stderr, "usage: phone_whisper MODEL VAD LANG PROMPT PCM START END THREADS TOKENS\n"); return 2; }
    const char * model = argv[1], * vad = argv[2], * lang = argv[3], * prompt_file = argv[4], * pcm = argv[5];
    long start = atol(argv[6]), end = atol(argv[7]);
    int threads = atoi(argv[8]), tokens = atoi(argv[9]);
    whisper_log_set(quiet, NULL);

    FILE * f = fopen(pcm, "rb"); if (!f) { perror(pcm); return 1; }
    long n = end - start;
    short * raw = malloc(n * sizeof(short));
    fseek(f, start * 2, SEEK_SET);
    n = (long) fread(raw, sizeof(short), n, f); fclose(f);
    float * audio = malloc(n * sizeof(float));
    for (long i = 0; i < n; i++) audio[i] = raw[i] / 32768.0f;   // PcmFileSound.readFloats
    free(raw);

    struct whisper_context_params cp = whisper_context_default_params();
    cp.use_gpu = false;
    struct whisper_context * ctx = whisper_init_from_file_with_params(model, cp);
    if (!ctx) { fprintf(stderr, "cannot load %s\n", model); return 1; }

    char * prompt = slurp(prompt_file);
    // ---- fullTranscribe, as in jni.c ----
    struct whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.print_realtime = false;
    params.print_progress = false;
    params.print_timestamps = false;
    params.print_special = false;
    params.translate = false;
    params.language = strcmp(lang, "-") ? lang : "auto";
    params.detect_language = false;
    params.n_threads = threads;
    params.no_context = true;
    params.single_segment = false;
    params.suppress_blank = true;
    params.suppress_nst = true;
    if (prompt && prompt[0]) params.initial_prompt = prompt;
    if (strcmp(vad, "-")) {
        params.vad = true;
        params.vad_model_path = vad;
        params.vad_params = whisper_vad_default_params();
        params.vad_params.speech_pad_ms = 250;   // Vad.PAD_MS
    }
    // ---- the one addition being measured ----
    params.token_timestamps = tokens != 0;

    struct timespec t0, t1;
    clock_gettime(CLOCK_MONOTONIC, &t0);
    int rc = whisper_full(ctx, params, audio, (int) n);
    if (rc != 0 && params.vad) { params.vad = false; rc = whisper_full(ctx, params, audio, (int) n); }
    clock_gettime(CLOCK_MONOTONIC, &t1);
    if (rc != 0) { fprintf(stderr, "whisper failed\n"); return 1; }
    double secs = (t1.tv_sec - t0.tv_sec) + (t1.tv_nsec - t0.tv_nsec) / 1e9;

    const long offset_ms = start * 1000 / 16000;
    const whisper_token eot = whisper_token_eot(ctx);
    printf("{\"seconds\": %.3f, \"language\": ", secs);
    json_string(whisper_lang_str(whisper_full_lang_id(ctx)));
    printf(", \"segments\": [");
    int ns = whisper_full_n_segments(ctx);
    for (int i = 0; i < ns; i++) {
        printf("%s\n {\"t0\": %ld, \"t1\": %ld, \"text\": ", i ? "," : "",
               offset_ms + whisper_full_get_segment_t0(ctx, i) * 10, offset_ms + whisper_full_get_segment_t1(ctx, i) * 10);
        json_string(whisper_full_get_segment_text(ctx, i));
        if (tokens) {
            printf(", \"tokens\": [");
            int nt = whisper_full_n_tokens(ctx, i);
            for (int k = 0; k < nt; k++) {
                whisper_token_data d = whisper_full_get_token_data(ctx, i, k);
                printf("%s{\"t0\": %ld, \"t1\": %ld, \"p\": %.3f, \"special\": %s, \"text\": ", k ? ", " : "",
                       offset_ms + whisper_full_get_token_t0(ctx, i, k) * 10, offset_ms + whisper_full_get_token_t1(ctx, i, k) * 10,
                       d.p, d.id >= eot ? "true" : "false");
                json_string(whisper_full_get_token_text(ctx, i, k));
                putchar('}');
            }
            putchar(']');
        }
        putchar('}');
    }
    printf("]}\n");
    whisper_free(ctx);
    free(audio); free(prompt);
    return 0;
}
