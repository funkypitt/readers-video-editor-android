package com.freedomfighter.readersvideoeditor.ui

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.freedomfighter.readers.speech.share.ModelFiles
import com.freedomfighter.readers.speech.whisper.Model
import com.freedomfighter.readers.speech.whisper.Models
import com.freedomfighter.readersvideoeditor.BuildConfig
import com.freedomfighter.readersvideoeditor.MainActivity
import com.freedomfighter.readersvideoeditor.R
import com.freedomfighter.readersvideoeditor.data.Align
import com.freedomfighter.readersvideoeditor.data.FontChoice
import com.freedomfighter.readersvideoeditor.data.TextSize
import com.freedomfighter.readersvideoeditor.net.RemoteUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The look of the app (each row turns to the next choice), the language and quality a new
 * project starts with, the transcription models on the phone, and what the app is.
 */
@Composable
fun SettingsScreen(activity: MainActivity) {
    val ctx = LocalContext.current
    val prefs = activity.app.prefs
    val s by prefs.settings.collectAsState()
    var menu by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<Model?>(null) }
    var modelsChanged by remember { mutableIntStateOf(0) }
    var importingModel by remember { mutableStateOf(false) }
    var importModelMsg by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val pickModel = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        importingModel = true
        importModelMsg = ""
        scope.launch {
            val slot = withContext(Dispatchers.IO) {
                val allowed = setOf(Models.NORMAL.file, Models.HIGH.file)
                val allSlots = listOf(Models.NORMAL.file, Models.HIGH.file, "qwen2.5-3b-instruct-q4_k_m.gguf", "gemma-3-4b-it-Q4_K_M.gguf")
                val preExisting = allSlots.filter { ModelFiles.own(ctx, it).isFile }.toSet()
                val hint = runCatching {
                    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    }
                }.getOrNull()
                val got = ModelFiles.importLocalUri(ctx, uri, hint)
                if (got != null && got !in allowed) {
                    if (got !in preExisting) {
                        ModelFiles.own(ctx, got).delete()
                        ModelFiles.refresh()
                    }
                    null
                } else got
            }
            importingModel = false
            modelsChanged++
            importModelMsg = if (slot != null) ctx.getString(R.string.local_model_imported, slot)
            else ctx.getString(R.string.local_model_unrecognised)
        }
    }
    val models by produceState(emptyList<Pair<Model, Boolean>>(), modelsChanged) {
        // (model, kept by this app) for every model the phone has, here or in a sibling app
        value = withContext(Dispatchers.IO) {
            Models.ALL.filter { Models.isDownloaded(ctx, it) }.map { it to Models.file(ctx, it).isFile }
        }
    }
    Page {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
            ScreenTitle(stringResource(R.string.settings), onBack = { activity.nav.back() })
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
                TextRow(stringResource(R.string.theme_row, themeName(s.theme))) { prefs.nextTheme() }
                TextRow(stringResource(R.string.font_row, stringResource(when (s.font) {
                    FontChoice.SERIF -> R.string.font_serif; FontChoice.SANS -> R.string.font_sans; FontChoice.MONO -> R.string.font_mono
                }))) { prefs.setFont(FontChoice.entries[(s.font.ordinal + 1) % FontChoice.entries.size]) }
                TextRow(stringResource(R.string.size_row, stringResource(when (s.textSize) {
                    TextSize.SMALL -> R.string.size_small; TextSize.MEDIUM -> R.string.size_medium; TextSize.LARGE -> R.string.size_large
                }))) { prefs.setTextSize(TextSize.entries[(s.textSize.ordinal + 1) % TextSize.entries.size]) }
                TextRow(stringResource(R.string.align_row, stringResource(if (s.align == Align.LEFT) R.string.align_left else R.string.align_center))) {
                    prefs.setAlign(if (s.align == Align.LEFT) Align.CENTER else Align.LEFT)
                }
                TextRow(stringResource(R.string.haptics_row, stringResource(if (s.haptics) R.string.yes else R.string.no))) { prefs.setHaptics(!s.haptics) }
                TextRow(stringResource(R.string.gesture_row), secondary = stringResource(if (s.twoTouches) R.string.gesture_two else R.string.gesture_handles)) { prefs.setTwoTouches(!s.twoTouches) }

                Small(stringResource(R.string.new_projects_header), Modifier.padding(horizontal = rowPadH).padding(top = 22.dp, bottom = 4.dp))
                TextRow(stringResource(R.string.default_quality_row, qualityName(ctx, s.model))) { menu = "quality" }

                Small(stringResource(R.string.models_header), Modifier.padding(horizontal = rowPadH).padding(top = 22.dp, bottom = 4.dp))
                if (models.isEmpty()) Small(stringResource(R.string.models_none), Modifier.padding(horizontal = rowPadH, vertical = 6.dp), maxLines = 3)
                val workActive = com.freedomfighter.readersvideoeditor.work.Live.projectId.isNotBlank() ||
                    com.freedomfighter.readersvideoeditor.work.Live.waiting.isNotEmpty()
                for ((m, own) in models) {
                    val sec = when {
                        !own -> stringResource(R.string.model_shared)
                        workActive -> stringResource(R.string.model_busy)
                        else -> stringResource(R.string.model_delete)
                    }
                    TextRow(
                        stringResource(R.string.model_row, qualityName(ctx, m.key), sizeText(ctx, m.mb * 1_000_000L)),
                        secondary = sec,
                        onClick = if (own && !workActive) ({ deleting = m }) else null,
                    )
                }
                TextRow(
                    stringResource(R.string.import_local_model),
                    secondary = when {
                        importingModel -> stringResource(R.string.importing_local_model)
                        importModelMsg.isNotBlank() -> importModelMsg
                        else -> stringResource(R.string.import_local_model_hint)
                    },
                    onClick = if (importingModel) null else ({ pickModel.launch(arrayOf("*/*")) }),
                )
                RemoteUi.SettingsRows()

                Small(stringResource(R.string.about_header), Modifier.padding(horizontal = rowPadH).padding(top = 22.dp, bottom = 4.dp))
                TextRow(stringResource(R.string.about_version, BuildConfig.VERSION_NAME), secondary = stringResource(R.string.about_licence))
                TextRow(stringResource(R.string.source_code), secondary = SOURCE) {
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SOURCE))) }
                }
                VSpace(24.dp)
            }
        }
        when (menu) {
            "quality" -> TextMenu(stringResource(R.string.quality_title), buildList {
                add(MenuItem(qualityName(ctx, "normal")) { prefs.setModel("normal") })
                if (highAllowed(ctx)) add(MenuItem(qualityName(ctx, "high"), ctx.getString(R.string.quality_high_slow)) { prefs.setModel("high") })
                else add(MenuItem(qualityName(ctx, "high"), ctx.getString(R.string.quality_high_memory)) { })
            }, onDismiss = { menu = "" })
        }
        deleting?.let { m ->
            TextMenu(stringResource(R.string.model_delete_title), listOf(
                MenuItem(stringResource(R.string.delete), stringResource(R.string.model_delete_hint)) {
                    Models.file(ctx, m).delete(); com.freedomfighter.readers.speech.share.ModelFiles.refresh(); modelsChanged++
                }), onDismiss = { deleting = null })
        }
    }
}

private const val SOURCE = "https://github.com/funkypitt/readers-video-editor-android"
