package com.freedomfighter.readersvideoeditor

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.freedomfighter.readersvideoeditor.data.Exports
import com.freedomfighter.readersvideoeditor.data.NotUsable
import com.freedomfighter.readersvideoeditor.data.Stage
import com.freedomfighter.readersvideoeditor.net.Fetcher
import com.freedomfighter.readersvideoeditor.ui.Busy
import com.freedomfighter.readersvideoeditor.ui.HomeScreen
import com.freedomfighter.readersvideoeditor.ui.LocalColors
import com.freedomfighter.readersvideoeditor.ui.Nav
import com.freedomfighter.readersvideoeditor.ui.Notice
import com.freedomfighter.readersvideoeditor.ui.ReaderTheme
import com.freedomfighter.readersvideoeditor.ui.Screen
import com.freedomfighter.readersvideoeditor.ui.SettingsScreen
import com.freedomfighter.readersvideoeditor.ui.SetupScreen
import com.freedomfighter.readersvideoeditor.ui.T
import com.freedomfighter.readersvideoeditor.ui.TextRow
import com.freedomfighter.readersvideoeditor.ui.WorkshopScreen
import com.freedomfighter.readersvideoeditor.ui.rowPadH
import com.freedomfighter.readersvideoeditor.ui.sizeText
import com.freedomfighter.readersvideoeditor.work.Live
import com.freedomfighter.readersvideoeditor.work.WorkService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : ComponentActivity() {
    val app get() = application as App
    val nav = Nav()

    /** A line at the foot of the screen; a tap dismisses it. */
    var notice by mutableStateOf("")
    /** Something long the screen waits for (copying a shared file). */
    var busy by mutableStateOf<Busy?>(null)

    private var relinking: String? = null
    private var srtProjectId: String? = null
    private var pendingTranscript: Pair<String, String>? = null

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) openPicked(uri)
    }
    private val relinker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val id = relinking ?: return@registerForActivityResult
        relinking = null
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { app.projects.relink(id, uri) }
            if (!ok) notice = getString(R.string.source_other)
        }
    }
    private val srtPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val id = srtProjectId ?: return@registerForActivityResult
        srtProjectId = null
        if (uri != null) startImportSrt(id, uri)
    }
    private val transcriptSaver = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val (name, text) = pendingTranscript ?: return@registerForActivityResult
        pendingTranscript = null
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { Exports.save(this@MainActivity, uri, name, text) }
            if (ok) {
                notice = getString(R.string.transcript_saved)
                Exports.share(this@MainActivity, name, "text/plain", getString(R.string.share_transcript_title))
            } else {
                notice = getString(R.string.error_not_readable)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            handle(intent)
        } else {
            nav.restore(savedInstanceState.getStringArrayList("nav_stack"))
            relinking = savedInstanceState.getString("relinking")
            srtProjectId = savedInstanceState.getString("srt_project")
        }
        setContent {
            val settings by app.prefs.settings.collectAsState()
            ReaderTheme(settings) {
                val colors = LocalColors.current
                val view = LocalView.current
                // The bars' icons follow the page: dark icons on a light theme, light on a dark one.
                LaunchedEffect(colors.isDark) {
                    WindowCompat.getInsetsController(window, view).apply {
                        isAppearanceLightStatusBars = !colors.isDark
                        isAppearanceLightNavigationBars = !colors.isDark
                    }
                }
                BackHandler(enabled = nav.stack.size > 1) { nav.back() }
                // A video fetched from an address opens on its page when on Home; if the person is
                // already working in another screen, announce it without pulling them away.
                LaunchedEffect(Live.fetched) {
                    val id = Live.fetched
                    if (id.isNotBlank()) {
                        Live.fetched = ""
                        if (nav.current is Screen.Home) {
                            openProject(id)
                        } else {
                            val title = app.projects.get(id)?.name.orEmpty()
                            if (title.isNotBlank()) notice = getString(R.string.fetched_ready, title)
                        }
                    }
                }
                Screens()
                busy?.let { BusyOverlay(it) }
                Notice(notice) { notice = "" }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList("nav_stack", nav.toStrings())
        relinking?.let { outState.putString("relinking", it) }
        srtProjectId?.let { outState.putString("srt_project", it) }
    }

    @Composable
    private fun Screens() {
        when (val s = nav.current) {
            is Screen.Home -> HomeScreen(this)
            is Screen.Project -> {
                val projects by app.projects.all.collectAsState()
                val p = projects.firstOrNull { it.id == s.id }
                when {
                    p == null -> LaunchedEffect(s) { nav.back() }
                    p.stage == Stage.READY -> WorkshopScreen(this, p)
                    else -> SetupScreen(this, p)
                }
            }
            is Screen.Settings -> SettingsScreen(this)
        }
    }

    @Composable
    private fun BusyOverlay(b: Busy) {
        val colors = LocalColors.current
        BackHandler { b.onStop?.invoke() }
        Box(Modifier.fillMaxSize().background(colors.bg.copy(alpha = 0.85f)), contentAlignment = Alignment.Center) {
            Column(Modifier.fillMaxWidth()) {
                T(if (b.percent >= 0) b.label.format(b.percent) else b.label, Modifier.padding(horizontal = rowPadH, vertical = 16.dp))
                b.onStop?.let { stop -> TextRow(getString(R.string.stop), onClick = stop) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /** A file handed over by another app: shared, or « open with »; in the private build, an address. */
    private fun handle(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            intent.getStringExtra(Intent.EXTRA_TEXT)?.let { Fetcher.addressIn(it) }?.let { startFetch(it) }
            return
        }
        val uri: Uri? = when (intent?.action) {
            Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                                  else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
            Intent.ACTION_VIEW -> intent.data
            else -> null
        }
        if (uri != null) openShared(uri)
    }

    fun pickFile() = runCatching { picker.launch(arrayOf("video/*", "audio/*")) }

    fun relink(id: String) {
        relinking = id
        runCatching { relinker.launch(arrayOf("video/*", "audio/*")) }
    }

    fun pickSubtitles(projectId: String) {
        srtProjectId = projectId
        runCatching {
            srtPicker.launch(arrayOf("application/x-subrip", "text/vtt", "text/plain", "*/*"))
        }
    }

    fun saveTranscript(stem: String, text: String) {
        val safe = stem.replace(Regex("[\\\\/:*?\"<>|\\n\\r\\t]"), " ").trim().ifBlank { "transcript" }.take(80) + ".txt"
        pendingTranscript = safe to text
        runCatching { transcriptSaver.launch(safe) }
    }

    fun openProject(id: String) {
        app.projects.touch(id)
        nav.go(Screen.Project(id))
    }

    private fun openPicked(uri: Uri) {
        val b = Busy(getString(R.string.opening), null)
        busy = b
        lifecycleScope.launch {
            try {
                val p = withContext(Dispatchers.IO) { app.projects.fromPicked(uri) }
                nav.home(); nav.go(Screen.Project(p.id))
            } catch (e: Exception) {
                notice = why(e)
            } finally { busy = null }
        }
    }

    private fun openShared(uri: Uri) {
        val stop = AtomicBoolean(false)
        val b = Busy(getString(R.string.copying), onStop = { stop.set(true) })
        b.percent = 0
        busy = b
        lifecycleScope.launch {
            try {
                val p = withContext(Dispatchers.IO) {
                    app.projects.fromShared(uri, { pc -> lifecycleScope.launch { b.percent = pc } }, { stop.get() })
                }
                if (p != null) { nav.home(); nav.go(Screen.Project(p.id)) }
            } catch (e: Exception) {
                notice = why(e)
            } finally { busy = null }
        }
    }

    private fun askNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            runCatching { notifications.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
        }
    }

    /** Produces a project's edit; the notification follows it once the app is left. */
    fun startExport(id: String, opts: com.freedomfighter.readersvideoeditor.export.ExportOptions) {
        askNotificationsIfNeeded()
        if (Live.errorProjectId == id) { Live.error = ""; Live.errorProjectId = "" }
        WorkService.export(this, id, opts)
    }

    /** The private build: fetches the video at [url] into a new project, which opens once it is here. */
    fun startFetch(url: String) {
        if (!Fetcher.AVAILABLE) return
        askNotificationsIfNeeded()
        WorkService.fetch(this, url)
    }

    fun deleteProject(id: String) {
        if (Live.busy(id)) {
            WorkService.cancelProject(this, id, delete = true)
        } else {
            lifecycleScope.launch(Dispatchers.IO) { app.projects.delete(id) }
        }
        nav.home()
    }

    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    /**
     * Starts a project's preparation (the sound, then its transcription). [fetchModel]: the person
     * pressed the button that says the model is downloaded first.
     */
    fun startPrepare(id: String, fetchModel: Boolean) {
        askNotificationsIfNeeded()
        app.projects.update(id) { it.copy(error = "") }
        if (Live.errorProjectId == id) { Live.error = ""; Live.errorProjectId = "" }
        WorkService.prepare(this, id, fetchModel)
    }

    /** Places the words of an `.srt` file onto [id]'s sound without running Whisper. */
    fun startImportSrt(id: String, srtUri: Uri) {
        askNotificationsIfNeeded()
        app.projects.update(id) { it.copy(error = "") }
        if (Live.errorProjectId == id) { Live.error = ""; Live.errorProjectId = "" }
        WorkService.importSrt(this, id, srtUri)
    }

    private fun why(e: Exception): String = when ((e as? NotUsable)?.reason) {
        NotUsable.Reason.NOT_MEDIA -> getString(R.string.error_not_media)
        NotUsable.Reason.NO_SOUND -> getString(R.string.error_no_sound)
        NotUsable.Reason.NO_SPACE -> getString(R.string.error_no_space, sizeText(this, (e as NotUsable).bytes))
        NotUsable.Reason.NOT_READABLE -> getString(R.string.error_not_readable)
        null -> getString(R.string.error_not_readable)
    }
}
