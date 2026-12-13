package com.freedomfighter.readersvideoeditor.cut

/**
 * The constants of the cutting method, as the desktop app has them
 * (readers-video-editor/readers_video_editor.py, lines 53–66). Any value changed here must be
 * written down in docs/NOTES.md with the measure that justifies it.
 */
object C {
    /** A gap this long between two words becomes a token "without words" of its own, markable like a word. */
    const val PAUSE_GAP = 2.0
    /** At the very start and end of the file the marker appears from this on: microphone noises sit there. */
    const val EDGE_GAP = 0.3
    /** Straight sound fade for every removal: short enough that taking one word out of a sentence still flows. */
    const val SOUND_FADE = 0.03
    /** Optional fade between two separate kept passages (and to black on video). */
    const val PASSAGE_FADE = 0.5
    const val FADE_DEFAULT = SOUND_FADE
    val FADES = listOf(0.0, 0.2, 0.5, 1.0, 1.5)
    /** A join that removes less than this is a straight cut in the picture: a fade there would blink. */
    const val IMAGE_FADE_MIN = 1.0
    /** The shortest fade, even with "fade = 0". */
    const val ANTI_CLICK = 0.01
    /**
     * Words placed from phrases, not heard one by one: the quiet point is looked for this far on
     * both sides. 0.15 s on the phone where the desktop has 0.25 s: measured on the bench
     * (bench/RAPPORT.md, docs/NOTES.md), 0.15 s puts the cuts closer to the desktop's on every
     * recording, median and 90th percentile both.
     */
    const val ESTIMATED_PLAY = 0.15
    /** The desktop's value, for the parity tests. */
    const val DESKTOP_ESTIMATED_PLAY = 0.25
    /** Below this, a dip is part of the speech. */
    const val PAUSE_SPEECH = 0.15
    /** From this on, a pause of the voice serves as a landmark for the ends of sentences. */
    const val PAUSE_MARK = 0.25
    /** A voice speaks from this much above the room of its recording. */
    const val VOICE_OVER_ROOM_DB = 12.0
    /** Subtitles with fewer sentence ends than one per this many words are taken as unpunctuated. */
    const val SRT_SENTENCE_WORDS = 60

    /** How far into a neighbouring word a cut searches for the true dip of the sound. */
    const val CUT_REACH = 0.4
    /** How far into a neighbouring passage without words a cut searches. */
    const val CUT_REACH_PAUSE = 1.0
    /** Pull towards the expected cut point, in dB per second away from it. */
    const val CUT_PULL = 15.0
    /** dB above the room's 10th-percentile floor below which every instant counts as silence. */
    const val CUT_FLOOR_ROOM = 4.0
    /** Inside a kept word, only a silence at least this long counts (protects plosive consonant closures). */
    const val CUT_KEPT_SILENCE = 0.20

    const val SENTENCE_END = ".!?…。！？"
    const val PUNCTUATION = "$SENTENCE_END,;:—–，、；："
    const val CLOSERS = "»\"”’')]   」』）】"

    /** No word lasts longer than this… */
    const val WORD_MAX_DUR = 3.0
    /** …nor this many times the median word of its segment. */
    const val WORD_RATIO = 4.0
    /** The length given back to such a word, in characters a second. */
    const val WORD_CPS = 14.0
}
