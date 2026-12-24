package app.htmlcleaner.ui

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.htmlcleaner.HtmlCleanerApp
import app.htmlcleaner.core.AppSettings
import app.htmlcleaner.core.HistoryEntry
import app.htmlcleaner.core.InputKind
import app.htmlcleaner.core.LogPolicy
import app.htmlcleaner.core.Str
import app.htmlcleaner.R
import app.htmlcleaner.service.ExportForegroundService
import app.htmlcleaner.core.Stage
import app.htmlcleaner.core.UrlInputManager
import app.htmlcleaner.export.ExportManager
import app.htmlcleaner.google.RichResultsAutomationEngine
import java.io.File

sealed class UiEvent {
    data class Navigate(val route: String) : UiEvent()
    data class Snackbar(val message: String) : UiEvent()
    /** Ask the user to grant the folder of an opened file (so output = input folder works). */
    data class AskInputFolder(val initialUri: Uri?) : UiEvent()
}

class MainViewModel(app: Application) : AndroidViewModel(app) {

    val container = (app as HtmlCleanerApp).container
    private val repo = container.repository
    private val engine = container.engine
    private val log = container.log

    val settings: StateFlow<AppSettings> = container.settings.state
    val session = repo.session
    val pipeline = repo.pipeline
    val googleState: StateFlow<RichResultsAutomationEngine.State> = engine.state
    val exportState = repo.exportManager.state
    val history: StateFlow<List<HistoryEntry>> = container.history.entries

    private val _url = MutableStateFlow("")
    val url: StateFlow<String> = _url.asStateFlow()
    private val _urlError = MutableStateFlow<String?>(null)
    val urlError: StateFlow<String?> = _urlError.asStateFlow()
    private val _fullscreen = MutableStateFlow(false)
    val fullscreen: StateFlow<Boolean> = _fullscreen.asStateFlow()

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    private var navigatedToPreviewFor: String? = null

    private val _logPolicy = MutableStateFlow(log.policy.snapshot())
    val logPolicy: StateFlow<LogPolicy.Snapshot> = _logPolicy.asStateFlow()

    init {
        log.policy.onChange { _logPolicy.value = log.policy.snapshot() }
        // mirror Google progress into the overall pipeline
        viewModelScope.launch {
            engine.state.collect { st ->
                if (repo.pipeline.value.stage == Stage.GOOGLE) {
                    if (st.paused != null) repo.failGoogle(st.pauseMessage ?: "pausiert")
                    else if (st.running) repo.updateGoogleProgress(st.progress, st.message)
                }
            }
        }
        // open the preview automatically once the processed HTML exists
        viewModelScope.launch {
            repo.session.collect { s ->
                if (s?.processedFile != null && navigatedToPreviewFor != s.id) {
                    navigatedToPreviewFor = s.id
                    _events.tryEmit(UiEvent.Navigate(Routes.PREVIEW))
                }
            }
        }
    }

    fun setUrl(v: String) { _url.value = v; _urlError.value = null }

    fun onSharedText(text: String) {
        UrlInputManager.extractFromSharedText(text)?.let { setUrl(it); log.i("Import", "URL per Teilen empfangen") }
            ?: if (text.trimStart().startsWith("<")) importHtmlText(text, InputKind.PASTE) else setUrl(text.trim())
    }

    private fun validUrl(): String? = when (val r = UrlInputManager.normalize(_url.value)) {
        is UrlInputManager.Result.Valid -> { if (r.url != _url.value) _url.value = r.url; r.url }
        is UrlInputManager.Result.Invalid -> { _urlError.value = r.reason; null }
    }

    private fun configureEngine() {
        val s = settings.value
        engine.configure(s.chunkSizeKiB, s.googleTimeoutSec, s.googleLanguage)
    }

    fun autoProcess() {
        val u = validUrl() ?: return
        engine.cancel()
        log.i("Import", "URL wird geprüft: $u")
        repo.newSession(u, InputKind.GOOGLE_AUTO)
        configureEngine()
        repo.updateGoogleProgress(0, Str.s(R.string.st_checking_url))
        engine.start(u, repo.rawTarget()) { outcome -> onGoogleOutcome(outcome) }
        _events.tryEmit(UiEvent.Navigate(Routes.PROCESSING))
    }

    fun openGoogleManual() {
        engine.cancel()
        val u = UrlInputManager.normalize(_url.value).let { (it as? UrlInputManager.Result.Valid)?.url }
        repo.newSession(u, InputKind.GOOGLE_MANUAL)
        configureEngine()
        repo.updateGoogleProgress(0, Str.s(R.string.g_opening))
        engine.openManual(u, repo.rawTarget()) { outcome -> onGoogleOutcome(outcome) }
        _events.tryEmit(UiEvent.Navigate(Routes.PROCESSING))
    }

    private fun onGoogleOutcome(o: RichResultsAutomationEngine.Outcome) {
        val e = o.extracted
        val s = repo.currentSession()
        if (o.testedUrl.isNotBlank() && s != null && s.originalUrl != o.testedUrl && (s.originalUrl == null || s.inputKind == InputKind.GOOGLE_MANUAL)) {
            log.i("Google", "Getestete Adresse: ${o.testedUrl}")
            repo.updateSession { it.copy(originalUrl = o.testedUrl) }
        }
        repo.onHtmlReceived(e.file, e.chars, e.sha256, e.chunks, e.chunkSize, e.source)
    }

    fun extractNow() {
        if (repo.currentSession() == null || repo.pipeline.value.stage != Stage.GOOGLE) {
            val u = UrlInputManager.normalize(_url.value).let { (it as? UrlInputManager.Result.Valid)?.url }
            repo.newSession(u, InputKind.GOOGLE_MANUAL)
            engine.prepareExtraction(u, repo.rawTarget()) { outcome -> onGoogleOutcome(outcome) }
        }
        configureEngine()
        engine.extractNow()
    }

    fun retryGoogle() { configureEngine(); engine.retry() }
    fun continueManually() = engine.continueManually()
    fun cancelGoogle() { engine.cancel(); repo.cancelAll() }

    /** Emergency fallback: HTML from the Android clipboard. */
    fun importFromClipboard() {
        val cm = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(getApplication())?.toString()
        if (text.isNullOrBlank()) { _events.tryEmit(UiEvent.Snackbar(Str.s(R.string.msg_clipboard_empty))); return }
        if (!text.contains('<')) { _events.tryEmit(UiEvent.Snackbar(Str.s(R.string.msg_clipboard_no_html))); return }
        importHtmlText(text, InputKind.CLIPBOARD)
    }

    fun importHtmlText(text: String, kind: InputKind = InputKind.PASTE) {
        if (repo.pipeline.value.stage == Stage.GOOGLE) engine.cancel()
        val u = UrlInputManager.normalize(_url.value).let { (it as? UrlInputManager.Result.Valid)?.url }
        repo.newSession(u, kind)
        val label = if (kind == InputKind.CLIPBOARD) "Zwischenablage" else "Texteingabe"
        viewModelScope.launch(Dispatchers.IO) { repo.onTextReceived(text, label) }
        _events.tryEmit(UiEvent.Navigate(Routes.IMPORT))
    }

    fun openHtmlFile(uri: Uri) {
        engine.cancel()
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            try {
                val (bytes, name) = withContext(Dispatchers.IO) {
                    val b = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw IllegalStateException(Str.s(R.string.msg_file_unreadable))
                    val n = runCatching { androidx.documentfile.provider.DocumentFile.fromSingleUri(ctx, uri)?.name }.getOrNull()
                    b to n
                }
                val inputTree = container.output.inputFolderFor(uri)
                val u = UrlInputManager.normalize(_url.value).let { (it as? UrlInputManager.Result.Valid)?.url }
                repo.newSession(u, InputKind.FILE, uri.toString(), inputTree, name)
                log.i("Import", "HTML-Datei geöffnet: ${name ?: uri.lastPathSegment} (${bytes.size} Bytes), Eingabeordner: ${inputTree?.let { container.output.labelFor(Uri.parse(it)) } ?: "nicht freigegeben"}")
                withContext(Dispatchers.IO) { repo.onBytesReceived(bytes, name ?: "Datei") }
                if (inputTree == null && settings.value.outputTreeUri == null) {
                    _events.tryEmit(UiEvent.AskInputFolder(container.output.parentFolderHint(uri)))
                }
            } catch (e: Exception) {
                log.e("Import", "Datei konnte nicht geöffnet werden", e)
                _events.tryEmit(UiEvent.Snackbar(Str.s(R.string.msg_file_open_failed, e.message ?: "?")))
            }
        }
    }

    /** Result of the "grant input folder" prompt – stored ONLY as input folder. */
    fun onInputFolderGranted(tree: Uri) {
        container.output.persist(tree, write = true)
        container.settings.setInputFolder(tree.toString())
        repo.updateSession { it.copy(inputTreeUri = tree.toString()) }
        log.i("Ordner", "Eingabeordner freigegeben: ${container.output.labelFor(tree)}")
    }

    /** Settings: default output folder – stored ONLY as output folder. */
    fun onOutputFolderChosen(tree: Uri) {
        container.output.persist(tree, write = true)
        container.settings.setOutputFolder(tree.toString())
        log.i("Ordner", "Standard-Ausgabeordner festgelegt: ${container.output.labelFor(tree)}")
    }

    fun clearOutputFolder() = container.settings.update { it.copy(outputTreeUri = null) }
    fun clearInputFolder() = container.settings.update { it.copy(inputTreeUri = null) }

    fun outputTargetDescription(): String {
        val d = container.output.decide(session.value?.inputTreeUri)
        return container.output.describe(d.target)
    }

    fun folderLabel(uri: String?): String? = uri?.let { container.output.labelFor(Uri.parse(it)) }

    fun startExport(formats: Set<ExportManager.Format>) {
        if (formats.isEmpty()) { _events.tryEmit(UiEvent.Snackbar(Str.s(R.string.msg_choose_format))); return }
        container.settings.update { it.copy(exportTxt = ExportManager.Format.TXT in formats, exportPdf = ExportManager.Format.PDF in formats, exportSdocx = ExportManager.Format.SDOCX in formats) }
        if (!repo.startExport(formats)) _events.tryEmit(UiEvent.Snackbar(Str.s(R.string.msg_no_processed)))
    }

    fun cancelExport() = repo.exportManager.cancel()

    fun reset() {
        engine.cancel()
        repo.reset()
        _url.value = ""; _urlError.value = null
        navigatedToPreviewFor = null
        _events.tryEmit(UiEvent.Navigate(Routes.IMPORT))
        _events.tryEmit(UiEvent.Snackbar(Str.s(R.string.msg_reset_done)))
    }

    fun resetEverything() {
        reset()
        container.settings.resetAll()
        _events.tryEmit(UiEvent.Snackbar(Str.s(R.string.msg_reset_all_done)))
    }

    /** „Beenden“: stops all work and the foreground service before the app closes. */
    fun prepareExit() {
        log.i("App", "Beenden über den Beenden-Button")
        container.cancelEverything()
        ExportForegroundService.stop(getApplication())
        log.flush()
    }

    // ---- debug protocol timing ----------------------------------------------------------
    fun setLogManual(on: Boolean) {
        log.policy.setManual(on)
        if (on) { log.startNewLog("Manuelle Aktivierung"); log.i("Log", "Protokollierung manuell aktiviert") }
    }
    fun setLogPermanent(on: Boolean) {
        log.policy.setPermanent(on)
        if (on) log.i("Log", "Dauerhafte Protokollierung eingeschaltet")
    }
    fun setLogMinutes(m: Int) = log.policy.setRestartMinutes(m)

    fun updateSettings(t: (AppSettings) -> AppSettings) = container.settings.update(t)

    fun toggleJavaScript() {
        val now = !settings.value.javaScriptEnabled
        container.settings.update { it.copy(javaScriptEnabled = now) }
        log.i("Render", "JavaScript für das lokale Rendering ${if (now) "aktiviert" else "deaktiviert"}")
    }

    fun setFullscreen(v: Boolean) { _fullscreen.value = v }

    fun onRendered(title: String?, ms: Long) = repo.onRendered(title, ms)

    fun registerDomSnapshot(provider: (suspend () -> File?)?) { repo.domSnapshotProvider = provider }

    // ---- history -------------------------------------------------------------------------
    fun reuseHistory(e: HistoryEntry) {
        e.url?.let { setUrl(it) }
        _events.tryEmit(UiEvent.Navigate(Routes.IMPORT))
    }

    fun openHistoryHtml(e: HistoryEntry) {
        val f = container.history.cachedHtmlFile(e) ?: run { _events.tryEmit(UiEvent.Snackbar(Str.s(R.string.msg_no_cached_html))); return }
        engine.cancel()
        repo.newSession(e.url, InputKind.HISTORY)
        viewModelScope.launch(Dispatchers.IO) { repo.onBytesReceived(f.readBytes(), "Verlauf") }
    }

    fun deleteHistory(e: HistoryEntry) = container.history.delete(e.id)
    fun clearHistory() = container.history.clear()

    // ---- logs ----------------------------------------------------------------------------
    fun logs(): List<File> { log.flush(); return log.listLogs() }
    fun latestLog(): File? = log.latestLog()
    fun deleteLogs(): Int = log.deleteAllLogs(keepCurrent = true)

    fun exportLogTo(target: Uri, file: File) {
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                ctx.contentResolver.openOutputStream(target, "w")?.use { o -> file.inputStream().use { it.copyTo(o) } }
            }.onSuccess { _events.tryEmit(UiEvent.Snackbar(Str.s(R.string.msg_log_exported))) }
                .onFailure { _events.tryEmit(UiEvent.Snackbar(Str.s(R.string.msg_log_export_failed, it.message ?: "?"))) }
        }
    }

    fun snackbar(msg: String) { _events.tryEmit(UiEvent.Snackbar(msg)) }
}
