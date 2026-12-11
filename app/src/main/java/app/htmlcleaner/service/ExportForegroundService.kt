package app.htmlcleaner.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import app.htmlcleaner.HtmlCleanerApp
import app.htmlcleaner.MainActivity
import app.htmlcleaner.R
import app.htmlcleaner.core.PipelineState
import app.htmlcleaner.core.Stage
import app.htmlcleaner.core.Str
import app.htmlcleaner.ui.formatDuration

/**
 * Keeps normalisation, image download and export alive while the app is
 * minimised or the screen is off, and shows the visible progress
 * notification (percentage, elapsed time, estimated remaining time and a
 * cancel button). Stops itself when idle.
 *
 * Android 15+ limits „dataSync“ foreground services to 6 hours per 24 hours;
 * [onTimeout] ends the work cleanly when that limit is reached.
 */
class ExportForegroundService : LifecycleService() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var watcher: Job? = null
    @Volatile private var stopping = false

    override fun onCreate() {
        super.onCreate()
        createChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_CANCEL) {
            val app = application as HtmlCleanerApp
            app.container.log.i("Service", "Abbrechen über die Benachrichtigung")
            app.container.cancelEverything()
        }
        stopping = false
        val n = build(Str.s(R.string.app_title), Str.s(R.string.notif_running), PipelineState(busy = true), true)
        ServiceCompat.startForeground(this, NOTIF_ID, n,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        acquireWakeLock()
        if (watcher == null) watcher = lifecycleScope.launch { watch() }
        return START_NOT_STICKY
    }

    /** Android 15+: the 6-hour limit for dataSync services was reached. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        val app = application as HtmlCleanerApp
        app.container.log.w("Service", "Zeitlimit für Hintergrundarbeit erreicht (Android, 6 Stunden) – Vorgang wird beendet")
        runCatching { app.container.cancelEverything() }
        postResult(Str.s(R.string.notif_timeout_title), Str.s(R.string.notif_timeout_text))
        stopping = true
        stopSelfNow()
    }

    private suspend fun watch() {
        val app = application as HtmlCleanerApp
        val repo = app.container.repository
        val nm = getSystemService(NotificationManager::class.java)
        combine(repo.pipeline, repo.exportManager.state) { p, e -> p to e }.collect { (p, e) ->
            val busy = p.busy || e.running
            val title = when (p.stage) {
                Stage.EXPORTING -> Str.s(R.string.notif_exporting, p.progress)
                Stage.DONE -> Str.s(R.string.st_done)
                Stage.ERROR -> Str.s(R.string.notif_error)
                else -> Str.s(R.string.notif_processing, p.progress)
            }
            val text = listOfNotNull(p.status.ifBlank { null }, p.detail).joinToString(" · ")
            if (!stopping) nm.notify(NOTIF_ID, build(title, text, p, busy))
            if (!busy) {
                lifecycleScope.launch {
                    delay(1500)
                    val p2 = repo.pipeline.value; val e2 = repo.exportManager.state.value
                    if (!p2.busy && !e2.running && !stopping) {
                        stopping = true
                        if (p2.stage == Stage.DONE || p2.stage == Stage.ERROR) postResult(p2.status, p2.detail)
                        stopSelfNow()
                    }
                }
            }
        }
    }

    private fun postResult(title: String, text: String?) {
        val nm = getSystemService(NotificationManager::class.java)
        val n = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .build()
        nm.notify(RESULT_ID, n)
    }

    private fun stopSelfNow() {
        releaseWakeLock()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun build(title: String, text: String, p: PipelineState, ongoing: Boolean): Notification {
        val b = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(ongoing)
            .setSilent(true)
            .setProgress(100, p.progress.coerceIn(0, 100), false)
            .setContentIntent(openApp())
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (p.startedAt > 0 && ongoing) {
            // elapsed time ticks by itself in the notification
            b.setWhen(p.startedAt).setShowWhen(true).setUsesChronometer(true)
            p.remaining()?.let { b.setSubText(Str.s(R.string.time_remaining, formatDuration(it))) }
        }
        if (ongoing) {
            val cancel = PendingIntent.getService(this, 1,
                Intent(this, ExportForegroundService::class.java).setAction(ACTION_CANCEL),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            b.addAction(0, Str.s(R.string.cancel), cancel)
        }
        return b.build()
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java)
        // never longer than Android allows for dataSync work (6 h)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "HtmlCleaner:work").apply { setReferenceCounted(false); acquire(MAX_RUNTIME_MS) }
    }

    private fun releaseWakeLock() { runCatching { wakeLock?.takeIf { it.isHeld }?.release() }; wakeLock = null }

    override fun onDestroy() {
        releaseWakeLock()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "export_progress"
        const val NOTIF_ID = 4711
        const val RESULT_ID = 4712
        const val ACTION_CANCEL = "app.htmlcleaner.action.CANCEL"
        const val MAX_RUNTIME_MS = 6 * 60 * 60 * 1000L

        /** Creates or renames (after a language change) the notification channel. */
        fun createChannel(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, Str.s(R.string.notif_channel_name), NotificationManager.IMPORTANCE_LOW).apply {
                description = Str.s(R.string.notif_channel_desc)
            })
        }

        fun ensureRunning(ctx: Context) {
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, ExportForegroundService::class.java)) }
                .onFailure { (ctx.applicationContext as? HtmlCleanerApp)?.container?.log?.w("Service", "Vordergrunddienst konnte nicht gestartet werden – Verarbeitung läuft ohne Dienst weiter", it) }
        }

        fun stop(ctx: Context) {
            runCatching { ctx.stopService(Intent(ctx, ExportForegroundService::class.java)) }
            runCatching { ctx.getSystemService(NotificationManager::class.java).cancel(NOTIF_ID) }
        }
    }
}
