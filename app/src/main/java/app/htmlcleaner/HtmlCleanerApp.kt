package app.htmlcleaner

import android.app.Application
import android.content.Context
import androidx.work.Configuration
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.htmlcleaner.core.DebugLogger
import app.htmlcleaner.core.HistoryManager
import app.htmlcleaner.core.ImageDownloader
import app.htmlcleaner.core.OutputDirectoryManager
import app.htmlcleaner.core.ProcessingRepository
import app.htmlcleaner.core.SettingsRepository
import app.htmlcleaner.core.Str
import app.htmlcleaner.export.ExportManager
import app.htmlcleaner.google.GoogleHtmlExtractor
import app.htmlcleaner.google.RichResultsAutomationEngine
import app.htmlcleaner.google.RichResultsController
import java.io.File
import java.util.concurrent.TimeUnit

/** Manual dependency container (MVVM + repository pattern without a DI framework). */
class AppContainer(val app: Application) {
    val log = DebugLogger(app)
    val settings = SettingsRepository(app)
    val history = HistoryManager(app)
    val output = OutputDirectoryManager(app, settings)
    val images = ImageDownloader(File(app.cacheDir, "images"), log)
    lateinit var repository: ProcessingRepository
        private set
    val googleController = RichResultsController(app, log)
    val extractor = GoogleHtmlExtractor(log)
    val engine: RichResultsAutomationEngine by lazy { RichResultsAutomationEngine(googleController, extractor, log, repository.scope) }

    init {
        repository = ProcessingRepository(app, log, settings, history, images) {
            ExportManager(app, log, settings, output, history) { repository }
        }
    }

    /** Stops the Google automation, processing and export (main thread). */
    fun cancelEverything() {
        runCatching { engine.cancel() }
        repository.cancelAll()
    }
}

class HtmlCleanerApp : Application(), Configuration.Provider {

    lateinit var container: AppContainer
        private set

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setMinimumLoggingLevel(android.util.Log.INFO).build()

    override fun onCreate() {
        super.onCreate()
        Str.init(this)
        container = AppContainer(this)
        container.log.startNewLog("App-Start")
        container.log.i("App", "Gestartet")
        // Remove temp files left behind by a crash (current session is empty at start).
        container.repository.cleanupStale(keepCurrent = false)
        val wm = WorkManager.getInstance(this)
        wm.enqueue(OneTimeWorkRequestBuilder<TempCleanupWorker>().build())
        wm.enqueueUniquePeriodicWork("temp-cleanup", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<TempCleanupWorker>(1, TimeUnit.DAYS).build())
    }
}

/**
 * WorkManager job: deletes stale temporary files (older than 12 h) from crashed
 * or abandoned sessions and trims old debug protocols (keeps the newest 100).
 */
class TempCleanupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as HtmlCleanerApp
        val cur = app.container.repository.currentSession()?.id
        val limit = System.currentTimeMillis() - 12 * 3600_000L
        var removed = 0
        File(applicationContext.cacheDir, "work").listFiles()?.forEach { f ->
            if (f.name != cur && f.lastModified() < limit) { f.deleteRecursively(); removed++ }
        }
        val logs = app.container.log.listLogs()
        logs.drop(100).forEach { it.delete() }
        if (removed > 0) app.container.log.i("Cleanup", "$removed veraltete temporäre Ordner entfernt")
        return Result.success()
    }
}
