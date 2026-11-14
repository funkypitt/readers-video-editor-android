![Reader's Video Editor](docs/banner.png)

# Reader's Video Editor (Android)

Cut a video or a sound recording by marking its transcript. The app writes down what is said;
you mark, as with a highlighter, the passages to keep — or the ones to cut — then listen to the
edit and produce it as a video or a sound file with soft joins. Everything happens on the phone:
no account, and nothing is sent anywhere.

## Key points

- A passage is selected as text is anywhere on the phone: hold a word, pull the two handles, then mark it, erase it or listen to it. A touch on a word plays from there. The settings offer another way: touch the first word, then the last.
- Transcription on the phone (whisper.cpp), in pieces of five minutes: stopped or interrupted, it picks up where it was.
- Slow rather than sent away: minutes for every ten minutes of recording, depending on the phone, more for the high quality.
- Cutting by whole sentences is the most precise; within a sentence a cut can fall a few tenths of a second off.
- The edit is made by the phone's own video encoder: a fade to black between distant passages, a square picture, or the sound alone.
- Files: the edit in `Movies/Reader's Video Editor`, its log in `Documents/Reader's Video Editor`.
- The transcription model (190 MB, or 574 MB for the high quality) is downloaded once, when you ask; it is shared with Reader's Recorder, Audio Player and Podcasts.
- Passages that sound like advertisements (« sponsored by », « promo code », « code promo », « Rabattcode », « código de descuento », « промокод »… in six languages, the same phrases and rule as the desktop app) are proposed as cuts, never cut until you choose: all at once, one by one, or dismissed. The phrases are in `app/src/main/java/com/freedomfighter/readersvideoeditor/cut/AdPatterns.kt`.
- A private build (never distributed: yt-dlp is GPLv3) also fetches videos from an address. For a YouTube video it can also propose the passages SponsorBlock's viewers marked as sponsor messages (asked with only the first four characters of a SHA-256 of the video's id; a setting, on by default).

The desktop app (Windows, macOS, Linux) is [readers-video-editor](https://github.com/funkypitt/readers-video-editor).
Notes on the measures behind some choices: [docs/NOTES.md](docs/NOTES.md); the plan and its log: [CHANTIER.md](CHANTIER.md).

## Build

    git clone --recursive https://github.com/funkypitt/readers-video-editor-android
    ./gradlew assemblePubliqueRelease

The speech module (`speech/`, [readers-speech](https://github.com/funkypitt/readers-speech)) builds whisper.cpp with the NDK.
Tests: `./gradlew testPubliqueDebugUnitTest` (the cutting method against the desktop's own numbers, `tools/golden.py`).

## Credits

Pierre Gallaz, with Claude Code. MIT licence.
