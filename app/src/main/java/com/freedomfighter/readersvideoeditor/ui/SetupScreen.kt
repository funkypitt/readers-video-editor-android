package com.freedomfighter.readersvideoeditor.ui

import android.app.ActivityManager
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.freedomfighter.readers.speech.whisper.Models
import com.freedomfighter.readers.speech.whisper.Prompts
import com.freedomfighter.readersvideoeditor.MainActivity
import com.freedomfighter.readersvideoeditor.R
import com.freedomfighter.readersvideoeditor.data.Prefs
import com.freedomfighter.readersvideoeditor.data.Project
import com.freedomfighter.readersvideoeditor.data.Stage
import com.freedomfighter.readersvideoeditor.work.Live
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * A project not transcribed yet: its name and length, the two choices that matter (the language
 * spoken, the quality) and the button that starts the work. Nothing starts without that press.
 */
@Composable
fun SetupScreen(activity: MainActivity, p: Project) {
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf("") }        // "", "language", "quality", "delete"
    var readable by remember(p.sourceUri) { mutableStateOf(true) }
    LaunchedEffect(p.sourceUri) { readable = withContext(Dispatchers.IO) { activity.app.projects.sourceReadable(p) } }
    val normalNote = qualityNote("normal")
    val highNote = qualityNote("high")
    val allowHigh = remember(ctx) { highAllowed(ctx) }

    Page {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
            ScreenTitle(p.name, onBack = { activity.nav.back() })
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
                Small(
                    clock(p.durationMs) + " · " + stringResource(if (p.hasVideo) R.string.kind_video else R.string.kind_sound),
                    Modifier.padding(horizontal = rowPadH).padding(top = 12.dp, bottom = 12.dp),
                )
                if (!readable) {
                    TextRow(stringResource(R.string.source_missing), secondary = stringResource(R.string.source_find),
                        onClick = { activity.relink(p.id) })
                    VSpace(12.dp)
                }
                // Chosen before the work starts; after that, the pieces already written were made with them.
                val choosing = p.stage == Stage.NEW && !Live.busy(p.id)
                TextRow(stringResource(R.string.spoken_language, spokenName(ctx, p.language.ifBlank { p.heardLanguage })),
                    onClick = if (choosing) ({ menu = "language" }) else null)
                TextRow(
                    stringResource(R.string.quality, qualityName(ctx, p.model)),
                    secondary = if (choosing) (if (p.model == "high") highNote else normalNote) else null,
                    onClick = if (choosing) ({ menu = "quality" }) else null,
                )
                VSpace(12.dp)
                WorkRows(activity, p, readable)
                if (!Live.busy(p.id) && readable) {
                    VSpace(8.dp)
                    TextRow(
                        stringResource(R.string.open_subtitles),
                        secondary = stringResource(R.string.open_subtitles_hint),
                        size = LocalTypo.current.title,
                        onClick = { activity.pickSubtitles(p.id) },
                    )
                }
                VSpace(28.dp)
                TextRow(stringResource(R.string.delete_project), size = LocalTypo.current.title, onClick = { menu = "delete" })
            }
        }
        when (menu) {
            "language" -> TextMenu(
                stringResource(R.string.spoken_language_title),
                Prompts.choices(Prefs.deviceLanguage()).map { code ->
                    MenuItem(languageName(ctx, code)) {
                        activity.app.projects.update(p.id) { it.copy(language = code, languageSure = false, error = "") }
                    }
                },
                onDismiss = { menu = "" },
            )
            "quality" -> TextMenu(
                stringResource(R.string.quality_title),
                buildList {
                    add(MenuItem(qualityName(ctx, "normal"), normalNote) { choose(activity, p, "normal") })
                    if (allowHigh) add(MenuItem(qualityName(ctx, "high"), "$highNote · ${ctx.getString(R.string.quality_high_slow)}") { choose(activity, p, "high") })
                    else add(MenuItem(qualityName(ctx, "high"), ctx.getString(R.string.quality_high_memory)) { })
                },
                onDismiss = { menu = "" },
            )
            "delete" -> TextMenu(
                stringResource(R.string.delete_project_title),
                listOf(MenuItem(
                    stringResource(R.string.delete),
                    stringResource(if (p.sourceCopied) R.string.delete_project_copied else R.string.delete_keeps_original),
                ) { activity.deleteProject(p.id) }),
                onDismiss = { menu = "" },
            )
        }
    }
}

private fun choose(activity: MainActivity, p: Project, model: String) {
    activity.app.projects.update(p.id) { it.copy(model = model) }
    activity.app.prefs.setModel(model)
}

/** A language in its own words, for the list to pick from: "français", "English"; "" is found by listening. */
fun languageName(ctx: Context, code: String): String =
    if (code.isBlank()) ctx.getString(R.string.language_detect)
    else Locale.forLanguageTag(code).let { it.getDisplayLanguage(it) }.ifBlank { code }

/** A language in the phone's words, inside a sentence: "anglais" on a French phone. */
fun spokenName(ctx: Context, code: String): String =
    if (code.isBlank()) ctx.getString(R.string.language_detect)
    else Locale.forLanguageTag(code).getDisplayLanguage(Locale.getDefault()).ifBlank { code }

fun qualityName(ctx: Context, model: String): String =
    ctx.getString(if (model == "high") R.string.quality_high else R.string.quality_normal)

/** Under the quality: whether the model is still to be fetched, and how big it is. */
@Composable
private fun qualityNote(model: String): String {
    val ctx = LocalContext.current
    var note by remember(model) { mutableStateOf("") }
    LaunchedEffect(model) { note = withContext(Dispatchers.IO) { modelNote(ctx, model) } }
    return note
}

fun modelNote(ctx: Context, model: String): String {
    val m = Models.byKey(model)
    return if (Models.isDownloaded(ctx, m)) ctx.getString(R.string.quality_present)
    else ctx.getString(R.string.quality_download, sizeText(ctx, m.mb * 1_000_000L))
}

/** The high-quality model needs room in memory that a small phone does not have. */
fun highAllowed(ctx: Context): Boolean {
    val info = ActivityManager.MemoryInfo()
    (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(info)
    return info.totalMem >= 5_500_000_000L    // "6 GB" phones report a little less than 6e9
}
