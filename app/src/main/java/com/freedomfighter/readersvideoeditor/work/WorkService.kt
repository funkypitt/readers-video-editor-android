package com.freedomfighter.readersvideoeditor.work

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.freedomfighter.readers.speech.whisper.Models
import com.freedomfighter.readers.speech.whisper.WhisperLib
import com.freedomfighter.readersvideoeditor.App
import com.freedomfighter.readersvideoeditor.MainActivity
import com.freedomfighter.readersvideoeditor.R
import android.net.Uri
import android.os.SystemClock
import androidx.media3.transformer.ExportException
import com.freedomfighter.readersvideoeditor.cut.PcmFileSound
import com.freedomfighter.readersvideoeditor.export.EditLog
import com.freedomfighter.readersvideoeditor.export.ExportOptions
import com.freedomfighter.readersvideoeditor.export.Exported
import com.freedomfighter.readersvideoeditor.export.Exporter
import com.freedomfighter.readersvideoeditor.net.Fetcher
import com.freedomfighter.readersvideoeditor.net.RemoteSkips
import com.freedomfighter.readersvideoeditor.net.RemoteUi
import com.freedomfighter.readersvideoeditor.ui.Mode
import com.freedomfighter.readersvideoeditor.ui.Workshop
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The long work, one job at a time, in the foreground under a wake lock, with a notification
 * that can stop it: fetching the transcription model, preparing a project (sound + transcription),
 * and — later — exporting the edit.
 *
 * Started only from the screen (Android refuses a foreground service started from the
 * background). After the process has been killed nothing restarts on its own: the home screen
 * offers to pick the work up, and [Prepare] carries on from the files.
 */
class WorkService : Service() {

    private enum class Kind { MODEL, PREPARE, SRT, EXPORT, FETCH }
    private data class Job(
        val projectId: String, val kind: Kind, val model: String = "",
        val options: ExportOptions? = null, val url: String = "", val srtUri: String = "",
    )

    private val queue = ConcurrentLinkedQueue<Job>()
    private val pendingDeletes = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val cancelled = AtomicBoolean(false)
    @Volatile private var running = false
    private var workerJob: kotlinx.coroutines.Job? = null
    private var lastStartId = 0
    private var lock: PowerManager.WakeLock? = null
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val app get() = application as App

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        when (intent?.action) {
            ACTION_CANCEL -> {
                cancelled.set(true); queue.clear(); Live.waiting.clear()
                WhisperLib.cancel(); Fetcher.cancel(Live.projectId)
                if (!running && workerJob?.isActive != true) finish()
                return START_NOT_STICKY
            }
            ACTION_CANCEL_PROJECT -> {
                val id = intent.getStringExtra(EXTRA_ID).orEmpty()
                val del = intent.getBooleanExtra(EXTRA_DELETE, false)
                if (id.isNotBlank()) {
                    queue.removeAll { it.projectId == id }
                    Live.waiting.remove(id)
                    if (Live.projectId == id) {
                        if (del) pendingDeletes += id
                        cancelled.set(true)
                        WhisperLib.cancel()
                        Fetcher.cancel(id)
                    } else if (del) {
                        scope.launch(Dispatchers.IO) { app.projects.delete(id) }
                    }
                }
                if (!running && workerJob?.isActive != true) finish()
                return START_NOT_STICKY
            }
        }
        val isProcessing = intent?.action == ACTION_PREPARE || intent?.action == ACTION_IMPORT_SRT || intent?.action == ACTION_EXPORT
        if (!goForeground(isProcessing)) return START_NOT_STICKY
        when (intent?.action) {
            ACTION_PREPARE -> {
                val id = intent.getStringExtra(EXTRA_ID) ?: return START_NOT_STICKY
                if (queue.none { it.projectId == id } && !Live.running(id)) {
                    val p = app.projects.get(id)
                    if (p != null && !Models.isDownloaded(this, Models.byKey(p.model)) && intent.getBooleanExtra(EXTRA_FETCH_MODEL, false))
                        queue += Job(id, Kind.MODEL, p.model)
                    queue += Job(id, Kind.PREPARE)
                    Live.waiting += id
                }
            }
            ACTION_IMPORT_SRT -> {
                val id = intent.getStringExtra(EXTRA_ID) ?: return START_NOT_STICKY
                val srtUri = intent.getStringExtra(EXTRA_SRT_URI) ?: return START_NOT_STICKY
                if (queue.none { it.projectId == id } && !Live.running(id)) {
                    queue += Job(id, Kind.SRT, srtUri = srtUri)
                    Live.waiting += id
                }
            }
            ACTION_FETCH -> {
                val url = intent.getStringExtra(EXTRA_URL) ?: return START_NOT_STICKY
                if (Fetcher.AVAILABLE && queue.none { it.url == url }) {
                    // The project's folder is made now, so that the work has a name to go by.
                    val id = app.projects.reserve()
                    queue += Job(id, Kind.FETCH, url = url)
                    Live.waiting += id
                    Live.fetchError = ""
                }
            }
            ACTION_EXPORT -> {
                val id = intent.getStringExtra(EXTRA_ID) ?: return START_NOT_STICKY
                if (queue.none { it.projectId == id } && !Live.running(id)) {
                    val opts = ExportOptions(
                        betweenFade = intent.getBooleanExtra(EXTRA_IMAGE_FADE, false),
                        square = intent.getBooleanExtra(EXTRA_SQUARE, false),
                        soundOnly = intent.getBooleanExtra(EXTRA_SOUND_ONLY, false),
                    )
                    queue += Job(id, Kind.EXPORT, options = opts)
                    Live.waiting += id
                }
            }
        }
        if (workerJob?.isActive != true) {
            running = true
            cancelled.set(false)
            val prev = workerJob
            workerJob = scope.launch {
                prev?.join()
                work()
                finish()
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun work() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ReadersVideoEditor:work")
            .apply { setReferenceCounted(false); acquire(6 * 60 * 60 * 1000L) }
        val ticker = scope.launch { while (isActive) { pushNotification(); delay(1500) } }
        try {
            while (true) {
                val job = queue.poll() ?: break
                if (job.projectId in pendingDeletes) {
                    withContext(Dispatchers.IO) { app.projects.delete(job.projectId) }
                    pendingDeletes.remove(job.projectId)
                    Live.waiting.remove(job.projectId)
                    continue
                }
                cancelled.set(false)
                Live.projectId = job.projectId
                if (job.kind != Kind.MODEL) Live.waiting.remove(job.projectId)
                if (job.kind == Kind.EXPORT && Live.exported?.first == job.projectId) Live.exported = null
                if (Live.errorProjectId == job.projectId) { Live.errorProjectId = ""; Live.error = "" }
                // The kind of foreground work follows the job: a download is data sync, the rest media processing.
                if (!goForeground(job.kind == Kind.PREPARE || job.kind == Kind.SRT || job.kind == Kind.EXPORT)) break
                try {
                    when (job.kind) {
                        Kind.MODEL -> fetchModel(job)
                        Kind.PREPARE -> prepare(job)
                        Kind.SRT -> importSrt(job)
                        Kind.EXPORT -> export(job)
                        Kind.FETCH -> fetch(job)
                    }
                } catch (e: Exception) {
                    android.util.Log.w(TAG, "work failed", e)
                    if (job.kind == Kind.FETCH) {
                        // Nothing to keep of a fetch that failed: no project is left behind.
                        app.projects.dir(job.projectId).deleteRecursively()
                        if (!cancelled.get()) Live.fetchError = RemoteUi.fetchError(this@WorkService, e.message ?: e.javaClass.simpleName).take(400)
                    } else if (!cancelled.get() && job.projectId !in pendingDeletes) {
                        val why = describe(e)
                        Live.error = why; Live.errorProjectId = job.projectId
                        app.projects.update(job.projectId) { it.copy(error = why) }
                        // A model that could not be fetched leaves nothing for the preparation to do.
                        if (job.kind == Kind.MODEL) { queue.removeAll { it.projectId == job.projectId }; Live.waiting.remove(job.projectId) }
                    }
                } finally {
                    if (pendingDeletes.remove(job.projectId)) {
                        queue.removeAll { it.projectId == job.projectId }
                        Live.waiting.remove(job.projectId)
                        withContext(Dispatchers.IO) { app.projects.delete(job.projectId) }
                    }
                    Live.clearActive(clearWaiting = false)
                }
            }
        } finally {
            ticker.cancel()
            for (delId in pendingDeletes.toList()) {
                pendingDeletes.remove(delId)
                withContext(Dispatchers.IO) { app.projects.delete(delId) }
            }
            Live.clearActive(clearWaiting = true)
            runCatching { if (lock?.isHeld == true) lock?.release() }
            running = false
        }
    }

    private suspend fun fetchModel(job: Job) {
        Live.progress(Live.MODEL, 0)
        if (!online()) throw Refused(Refused.Reason.NO_NETWORK)
        withContext(Dispatchers.IO) {
            Models.download(this@WorkService, Models.byKey(job.model), { Live.progress(Live.MODEL, it) }, { cancelled.get() })
        }
        if (!cancelled.get() && !Models.isDownloaded(this, Models.byKey(job.model))) throw Refused(Refused.Reason.NO_NETWORK)
    }

    private suspend fun prepare(job: Job) {
        Live.progress(Live.EXTRACT, 0)
        withContext(Dispatchers.Default) {
            Prepare(this@WorkService, app.projects, job.projectId,
                { phase, percent -> Live.progress(phase, percent) },
                { cancelled.get() }).run()
        }
    }

    private suspend fun importSrt(job: Job) {
        Live.progress(Live.EXTRACT, 0)
        val raw = withContext(Dispatchers.IO) {
            contentResolver.openInputStream(Uri.parse(job.srtUri))?.use { input ->
                val bytes = input.readBytes()
                if (bytes.size > 10 * 1024 * 1024) throw Refused(Refused.Reason.EMPTY_SRT)
                bytes.toString(Charsets.UTF_8)
            } ?: throw Refused(Refused.Reason.SOURCE_GONE)
        }
        withContext(Dispatchers.Default) {
            Prepare(this@WorkService, app.projects, job.projectId,
                { phase, percent -> Live.progress(phase, percent) },
                { cancelled.get() }).importSrt(raw)
        }
    }

    /** A video from an address, into a new project's folder; the project then waits on its page. */
    private suspend fun fetch(job: Job) {
        Live.progress(Live.FETCH, 0)
        if (!online()) throw Refused(Refused.Reason.NO_NETWORK)
        val dir = app.projects.dir(job.projectId)
        val got = withContext(Dispatchers.IO) {
            Fetcher.fetch(this@WorkService, job.url, dir, job.projectId,
                { Live.progress(Live.FETCH, it.coerceIn(0, 99)) }, { cancelled.get() },
                onUpdating = { Live.progress(Live.UPDATE, 0) })
        }
        if (got == null || cancelled.get()) { dir.deleteRecursively(); return }
        withContext(Dispatchers.IO) { app.projects.fromFetched(job.projectId, got.file, got.title) }
        // Which passages its viewers marked as sponsor messages: asked on the side, silent if it fails.
        RemoteSkips.remember(dir, got.videoKey)
        if (got.videoKey != null) { val ctx = applicationContext; kotlin.concurrent.thread(isDaemon = true) { runCatching { RemoteSkips.lookup(ctx, dir) } } }
        Live.fetched = job.projectId
    }

    /** The edit, produced, put where the person finds it, with its log beside it. */
    private suspend fun export(job: Job) {
        val opts = job.options ?: return
        val p = app.projects.get(job.projectId) ?: return
        Live.progress(Live.EXPORT, 0)
        val pcm = app.projects.file(p.id, Prepare.SOUND)
        val duration = pcm.length() / 2 / 16_000.0
        val ws = withContext(Dispatchers.IO) {
            Workshop.open(app.projects.file(p.id, Prepare.TOKENS), app.projects.file(p.id, "selection.json"), duration)
        } ?: return
        ws.betweenFade = opts.betweenFade
        val cuts = withContext(Dispatchers.Default) { PcmFileSound(pcm).use { ws.computeCuts(it) } }
        if (cuts.isEmpty()) return
        val video = p.hasVideo && !opts.soundOnly
        val composition = Exporter.composition(Uri.parse(p.sourceUri), cuts, opts, p.hasVideo, p.width, p.height)
        val out = File(cacheDir, "export/${p.id}.partial.${if (video) "mp4" else "m4a"}")
        val started = SystemClock.elapsedRealtime()
        try {
            val ok = try {
                Exporter.run(this, composition, out, video, Exporter.outputShortSide(p.width, p.height),
                    { Live.progress(Live.EXPORT, it.coerceIn(0, 99)) }, { cancelled.get() })
            } catch (e: ExportException) {
                throw IllegalStateException(e.errorCodeName, e)
            }
            if (!ok) return
            android.util.Log.d(TAG, "export: done in ${SystemClock.elapsedRealtime() - started} ms, ${out.length()} bytes")
            Live.progress(Live.EXPORT, 100)
            val (uri, name) = withContext(Dispatchers.IO) { Exporter.publish(this@WorkService, out, p.name, !video) }
            val log = EditLog.text(this, p.name, name, duration, ws.tokens, cuts, ws.mode == Mode.CUT, opts, video)
            val logUri = withContext(Dispatchers.IO) { Exporter.publishLog(this@WorkService, name, log) }
            Live.exported = p.id to Exported(uri, name, if (video) "video/mp4" else "audio/mp4", logUri)
        } finally {
            out.delete()
        }
    }

    private fun online(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /**
     * Why the work stopped, as a code kept with the project and turned into words only when shown
     * (`ui.errorText`): written as text, it stayed in the language the phone had at that moment.
     */
    private fun describe(e: Exception): String = when ((e as? Refused)?.reason) {
        Refused.Reason.NO_SPACE -> "NO_SPACE:" + (e as Refused).bytes
        Refused.Reason.LANGUAGE -> "LANGUAGE:" + (e as Refused).detail
        null -> if (e is IllegalStateException && e.cause is ExportException) "EXPORT:" + (e.cause as ExportException).errorCodeName
                else ("FAILED:" + (e.message ?: e.javaClass.simpleName)).take(400)
        else -> (e as Refused).reason.name
    }

    // ---- the service around the work ----

    private fun finish() {
        if (running) return
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelfResult(lastStartId)
    }

    override fun onDestroy() {
        scope.cancel()
        runCatching { if (lock?.isHeld == true) lock?.release() }
        super.onDestroy()
    }

    /** Media processing where Android has that kind (15 and later), data sync before. */
    private fun goForeground(processing: Boolean): Boolean = try {
        val type = if (processing && Build.VERSION.SDK_INT >= 35) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
                   else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        startForeground(NOTIF_ID, buildNotification(), type)
        true
    } catch (e: Exception) {
        // Android 15+: the day's budget for this kind of service is spent. Said on the project.
        giveUp(); false
    }

    /**
     * Android 15+: the six hours a day are spent and the system wants the service gone within
     * seconds. Whatever pieces are written stay written; the project says where it stopped.
     */
    override fun onTimeout(startId: Int, fgsType: Int) { giveUp() }

    private fun giveUp() {
        cancelled.set(true)
        WhisperLib.cancel()
        val id = Live.projectId.ifBlank { queue.peek()?.projectId.orEmpty() }
        if (id.isNotBlank()) {
            Fetcher.cancel(id)
            val why = "SYSTEM_STOPPED"
            Live.errorProjectId = id; Live.error = why
            app.projects.update(id) { it.copy(error = why) }
        }
        queue.clear()
        Live.clearActive(clearWaiting = true)
        running = false
        runCatching { if (lock?.isHeld == true) lock?.release() }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun pushNotification() =
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIF_ID, buildNotification())

    private fun buildNotification(): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.channel_work), NotificationManager.IMPORTANCE_LOW)
                .apply { setSound(null, null); enableVibration(false) }
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cancel = PendingIntent.getService(
            this, 1, Intent(this, WorkService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = app.projects.get(Live.projectId)?.name ?: getString(R.string.app_name)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(phaseLabel(this, Live.phase, Live.percent))
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentIntent(open)
            .setOnlyAlertOnce(true).setOngoing(true).setShowWhen(false)
            .setProgress(100, Live.percent, Live.phase.isEmpty() || Live.phase == Live.LAYOUT)
            .addAction(0, getString(R.string.stop), cancel)
            .build()
    }

    companion object {
        private const val TAG = "ReadersVideoEditor"
        const val ACTION_PREPARE = "com.freedomfighter.readersvideoeditor.PREPARE"
        const val ACTION_IMPORT_SRT = "com.freedomfighter.readersvideoeditor.IMPORT_SRT"
        const val ACTION_CANCEL = "com.freedomfighter.readersvideoeditor.CANCEL"
        const val ACTION_CANCEL_PROJECT = "com.freedomfighter.readersvideoeditor.CANCEL_PROJECT"
        const val ACTION_EXPORT = "com.freedomfighter.readersvideoeditor.EXPORT"
        const val ACTION_FETCH = "com.freedomfighter.readersvideoeditor.FETCH"
        const val EXTRA_URL = "url"
        const val EXTRA_SRT_URI = "srt_uri"
        const val EXTRA_IMAGE_FADE = "image_fade"
        const val EXTRA_SQUARE = "square"
        const val EXTRA_SOUND_ONLY = "sound_only"
        const val EXTRA_ID = "id"
        const val EXTRA_DELETE = "delete"
        const val EXTRA_FETCH_MODEL = "fetch_model"
        private const val CHANNEL_ID = "work"
        private const val NOTIF_ID = 7

        /** Starts (or queues) a project's preparation; [fetchModel]: the person agreed to download the model first. */
        fun prepare(ctx: Context, id: String, fetchModel: Boolean) = ContextCompat.startForegroundService(
            ctx, Intent(ctx, WorkService::class.java).setAction(ACTION_PREPARE).putExtra(EXTRA_ID, id).putExtra(EXTRA_FETCH_MODEL, fetchModel)
        )

        /** Places the words of an `.srt` file onto [id]'s sound without running Whisper. */
        fun importSrt(ctx: Context, id: String, srtUri: Uri) = ContextCompat.startForegroundService(
            ctx, Intent(ctx, WorkService::class.java).setAction(ACTION_IMPORT_SRT).putExtra(EXTRA_ID, id).putExtra(EXTRA_SRT_URI, srtUri.toString())
        )

        /** Produces a project's edit with [opts]. */
        fun export(ctx: Context, id: String, opts: ExportOptions) = ContextCompat.startForegroundService(
            ctx, Intent(ctx, WorkService::class.java).setAction(ACTION_EXPORT).putExtra(EXTRA_ID, id)
                .putExtra(EXTRA_IMAGE_FADE, opts.betweenFade)
                .putExtra(EXTRA_SQUARE, opts.square).putExtra(EXTRA_SOUND_ONLY, opts.soundOnly)
        )

        /** Fetches the video at [url] (private build) into a new project. */
        fun fetch(ctx: Context, url: String) = ContextCompat.startForegroundService(
            ctx, Intent(ctx, WorkService::class.java).setAction(ACTION_FETCH).putExtra(EXTRA_URL, url)
        )

        fun cancel(ctx: Context) {
            if (Live.projectId.isNotBlank() || Live.waiting.isNotEmpty()) {
                runCatching { ctx.startService(Intent(ctx, WorkService::class.java).setAction(ACTION_CANCEL)) }
            }
        }

        fun cancelProject(ctx: Context, id: String, delete: Boolean = false) {
            runCatching {
                ctx.startService(
                    Intent(ctx, WorkService::class.java)
                        .setAction(ACTION_CANCEL_PROJECT)
                        .putExtra(EXTRA_ID, id)
                        .putExtra(EXTRA_DELETE, delete),
                )
            }
        }

        /** The phase in words, with what is left to wait when that can be said. */
        fun phaseLabel(ctx: Context, phase: String, percent: Int): String {
            val label = when (phase) {
                Live.MODEL -> ctx.getString(R.string.phase_model, percent)
                Live.FETCH -> ctx.getString(R.string.phase_fetch, percent)
                Live.UPDATE -> ctx.getString(R.string.phase_update)
                Live.EXTRACT -> ctx.getString(R.string.phase_extract, percent)
                Live.LANGUAGE -> ctx.getString(R.string.phase_language)
                Live.TRANSCRIBE -> ctx.getString(R.string.phase_transcribe, percent)
                Live.LAYOUT -> ctx.getString(R.string.phase_layout)
                Live.EXPORT -> ctx.getString(R.string.phase_export, percent)
                else -> ctx.getString(R.string.state_waiting)
            }
            val rest = Live.remaining(phase, percent)
            return if (rest < 0) label else label + " · " + remainingText(ctx, rest)
        }

        fun remainingText(ctx: Context, ms: Long): String {
            val min = ((ms + 59_999) / 60_000).toInt()
            return if (min < 60) ctx.getString(R.string.remaining_min, min.coerceAtLeast(1))
                   else ctx.getString(R.string.remaining_h, min / 60, min % 60)
        }
    }
}
