package com.freedomfighter.readersvideoeditor.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The inks, the phone's choice between them, then the Plume palettes (see [Palettes]). */
enum class ThemeMode { DARK, LIGHT, SYSTEM, LAVANDE, SAUGE, NORDIQUE, TERRACOTTA, COQUETTE, MILITANTE, TORRIDE, NATURE }
enum class FontChoice { SERIF, SANS, MONO }
enum class TextSize { SMALL, MEDIUM, LARGE }
enum class Align { LEFT, CENTER }

data class Settings(
    val theme: ThemeMode = ThemeMode.DARK,
    /** Serif by default: the page is a text to read before it is a list of words to cut. */
    val font: FontChoice = FontChoice.SERIF,
    val textSize: TextSize = TextSize.MEDIUM,
    val align: Align = Align.LEFT,
    val haptics: Boolean = true,
    /** A passage is chosen by touching its first word then its last, instead of the phone's text selection. */
    val twoTouches: Boolean = false,
    /** The transcription model a new project starts with: "normal" or "high" (see Models.byKey). */
    val model: String = "normal",
    /** When yt-dlp was last brought up to date, in the build that has one. */
    val ytdlpUpdated: Long = 0,
    /** For a video fetched from an address: ask which passages its viewers marked as sponsor messages. */
    val skipLookup: Boolean = true,
)

class Prefs(context: Context) {
    private val sp: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<Settings> = _settings
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> _settings.value = read() }
    init { sp.registerOnSharedPreferenceChangeListener(listener) }

    private fun read() = Settings(
        theme = enumOr(sp.getString("theme", null), ThemeMode.DARK),
        font = enumOr(sp.getString("font", null), FontChoice.SERIF),
        textSize = enumOr(sp.getString("text_size", null), TextSize.MEDIUM),
        align = enumOr(sp.getString("align", null), Align.LEFT),
        haptics = sp.getBoolean("haptics", true),
        twoTouches = sp.getBoolean("two_touches", false),
        model = sp.getString("model", "normal") ?: "normal",
        ytdlpUpdated = sp.getLong("ytdlp_updated", 0),
        skipLookup = sp.getBoolean("skip_lookup", true),
    )

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        name?.let { runCatching { enumValueOf<E>(it) }.getOrNull() } ?: default

    fun setTheme(m: ThemeMode) = sp.edit().putString("theme", m.name).apply()
    fun setFont(f: FontChoice) = sp.edit().putString("font", f.name).apply()
    fun setTextSize(t: TextSize) = sp.edit().putString("text_size", t.name).apply()
    fun setAlign(a: Align) = sp.edit().putString("align", a.name).apply()
    fun setHaptics(v: Boolean) = sp.edit().putBoolean("haptics", v).apply()
    fun setTwoTouches(v: Boolean) = sp.edit().putBoolean("two_touches", v).apply()
    fun setModel(v: String) = sp.edit().putString("model", v).apply()
    fun setSkipLookup(v: Boolean) = sp.edit().putBoolean("skip_lookup", v).apply()
    fun setYtdlpUpdated(at: Long) = sp.edit().putLong("ytdlp_updated", at).apply()

    /** One tap: the next theme, round and round — the two inks first, then the Plume palettes. */
    fun nextTheme() = setTheme(Palettes.next(_settings.value.theme))

    /**
     * The language a new project starts with: none, it is found by listening (see
     * readers-speech `Language`). Neither the phone's language nor the last one chosen: either
     * sends an English video to be transcribed as French by whoever does not look twice.
     */
    fun newProjectLanguage(): String = ""

    companion object {
        /** The phone's language: offered first among the languages chosen by hand. */
        fun deviceLanguage(): String = java.util.Locale.getDefault().language.takeIf { it.isNotBlank() } ?: "en"
    }
}
