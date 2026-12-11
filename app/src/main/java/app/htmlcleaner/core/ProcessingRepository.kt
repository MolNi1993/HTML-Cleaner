package app.htmlcleaner.core

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.htmlcleaner.R
import app.htmlcleaner.export.ExportManager
import app.htmlcleaner.service.ExportForegroundService
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class InputKind { GOOGLE_AUTO, GOOGLE_MANUAL, CLIPBOARD, FILE, PASTE, HISTORY }

data class Session(
    val id: String,
    val originalUrl: String?,
    val inputKind: InputKind,
    val inputDocumentUri: String? = null,
    val inputTreeUri: String? = null,
    val inputFileName: String? = null,
    val rawFile: File? = null,
    val processedFile: File? = null,
    val rawChars: Long = 0,
    val rawBytes: Long = 0,
    val rawSha256: String? = null,
    val encoding: String? = null,
    val meta: HtmlNormalizer.PageMeta? = null,
    val renderedTitle: String? = null,
    val googleChunks: Int = 0,
    val googleChunkSize: Int = 0,
    val googleSource: String? = null,
    val imagesTotal: Int = 0,
    val imagesOk: Int = 0,
    val imagesFailed: Int = 0,
    val renderMillis: Long? = null,
    val startedAt: Long = System.currentTimeMillis(),
) {
    val baseUrl: String get() = meta?.baseUrl ?: originalUrl ?: "about:blank"
    val bestTitle: String? get() = renderedTitle?.takeIf { it.isNotBlank() && it != originalUrl && !it.startsWith("data:") } ?: meta?.title ?: meta?.ogTitle
}

enum class Stage { IDLE, GOOGLE, RECEIVED, NORMALIZING, RENDERING, RESOURCES, READY, EXPORTING, DONE, ERROR }

data class PipelineState(
    val stage: Stage = Stage.IDLE,
    val progress: Int = 0,
    val status: String = "",
    val detail: String? = null,
    val error: String? = null,
    val busy: Boolean = false,
    /** Start of the current run (processing or export); 0 = no run yet. */
    val startedAt: Long = 0L,
    /** Progress value at the start of the run (export runs start at 80 %). */
    val startProgress: Int = 0,
    /** Progress value at which the run is finished (80 = ready to export, 100 = exported). */
    val targetProgress: Int = 100,
    /** When the run stopped (finished, paused, failed); 0 while it is running. */
    val endedAt: Long = 0L,
) {
    /** Elapsed time of the current run in ms. */
    fun elapsed(now: Long = System.currentTimeMillis()): Long =
        if (startedAt == 0L) 0L else ((if (endedAt > 0) endedAt else now) - startedAt).coerceAtLeast(0)

    /** Estimated remaining time in ms, or null while not enough progress is known. */
    fun remaining(now: Long = System.currentTimeMillis()): Long? {
        if (!busy || startedAt == 0L) return null
        val done = progress - startProgress
        val total = targetProgress - startProgress
        val el = elapsed(now)
        if (total <= 0 || done < 2 || el < 2_000) return null
        if (progress >= targetProgress) return 0L
        return (el.toDouble() * (total - done) / done).toLong()
    }
}

/**
 * Holds the current processing session and runs every step after the HTML has
 * been received (normalisation, resource analysis, image download, export).
 * Work runs in an application-wide scope and is kept alive by
 * [ExportForegroundService] while the app is minimised or the screen is off.
 */
class ProcessingRepository(
    private val context: Context,
    private val log: DebugLogger,
    private val settings: SettingsRepository,
    private val history: HistoryManager,
    val images: ImageDownloader,
    private val exportManagerFactory: () -> ExportManager,
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val workRoot = File(context.cacheDir, "work").apply { mkdirs() }

    private val _session = MutableStateFlow<Session?>(null)
    val session: StateFlow<Session?> = _session.asStateFlow()
    private val _pipeline = MutableStateFlow(PipelineState())
    val pipeline: StateFlow<PipelineState> = _pipeline.asStateFlow()

    val exportManager: ExportManager by lazy { exportManagerFactory() }

    private var processingJob: Job? = null

    /** Keeps run start / end times when a new state is published. */
    private fun emit(new: PipelineState) {
        val old = _pipeline.value
        val start = if (new.startedAt > 0) new.startedAt else old.startedAt
        val startP = if (new.startedAt > 0) new.startProgress else old.startProgress
        val target = if (new.startedAt > 0) new.targetProgress else old.targetProgress
        val end = if (new.busy) 0L else if (old.busy || old.endedAt == 0L) System.currentTimeMillis() else old.endedAt
        _pipeline.value = new.copy(startedAt = start, startProgress = startP, targetProgress = target, endedAt = if (start == 0L) 0L else end)
    }

    private fun processingTarget(): Int = if (settings.current.autoExportAfterProcessing) 100 else 80

    /** Starts the time measurement for an export run. */
    fun beginExportRun() {
        _pipeline.update { it.copy(startedAt = System.currentTimeMillis(), startProgress = 80, targetProgress = 100, endedAt = 0L, busy = true) }
    }
    private var imageJob: Job? = null

    /** Provider for the live DOM of the preview (used when JavaScript rendering is on). */
    @Volatile var domSnapshotProvider: (suspend () -> File?)? = null

    fun sessionDir(s: Session = _session.value!!): File = File(workRoot, s.id).apply { mkdirs() }

    fun newSession(url: String?, kind: InputKind, docUri: String? = null, inputTree: String? = null, fileName: String? = null): Session {
        processingJob?.cancel(); imageJob?.cancel()
        _session.value?.let { old -> File(workRoot, old.id).deleteRecursively() }
        images.clear()
        val id = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        val s = Session(id = id, originalUrl = url, inputKind = kind, inputDocumentUri = docUri, inputTreeUri = inputTree, inputFileName = fileName)
        _session.value = s
        _pipeline.value = PipelineState(stage = if (kind == InputKind.GOOGLE_AUTO || kind == InputKind.GOOGLE_MANUAL) Stage.GOOGLE else Stage.RECEIVED,
            status = Str.s(R.string.st_started), busy = true, startedAt = System.currentTimeMillis(),
            startProgress = 0, targetProgress = processingTarget())
        log.startNewLog("Verarbeitung (${kind.name})", url)
        log.i("Session", "Neue Sitzung $id, Eingabe: ${kind.name}${url?.let { ", URL: $it" } ?: ""}")
        return s
    }

    fun rawTarget(): File = File(sessionDir(), "rawGoogleHtml.html")

    fun updateGoogleProgress(progress: Int, message: String, detail: String? = null) {
        emit(PipelineState(Stage.GOOGLE, progress.coerceIn(0, 55), message, detail, busy = true))
    }

    fun setPipeline(stage: Stage, progress: Int, status: String, detail: String? = null, busy: Boolean = true, error: String? = null) {
        emit(PipelineState(stage, progress.coerceIn(0, 100), status, detail, error, busy))
    }

    fun failGoogle(message: String) {
        emit(_pipeline.value.copy(status = Str.s(R.string.st_paused), detail = message, busy = false, startedAt = 0L))
    }

    /**
     * Entry point once the complete HTML is available as a file. The original is
     * never modified; a processed working copy is created next to it.
     */
    fun onHtmlReceived(raw: File, chars: Long, sha: String, chunks: Int = 0, chunkSize: Int = 0, source: String? = null, encoding: String = "UTF-8") {
        val s = _session.value ?: return
        val rawFinal = File(sessionDir(s), "rawGoogleHtml.html")
        if (raw.absolutePath != rawFinal.absolutePath) { raw.copyTo(rawFinal, overwrite = true); raw.delete() }
        rawFinal.setReadOnly()
        _session.value = s.copy(rawFile = rawFinal, rawChars = chars, rawBytes = rawFinal.length(), rawSha256 = sha,
            googleChunks = chunks, googleChunkSize = chunkSize, googleSource = source, encoding = encoding)
        log.i("HTML", "Original gesichert (rawGoogleHtml): ${rawFinal.length()} Bytes, $chars Zeichen, Kodierung $encoding, SHA-256 $sha, Zeitpunkt ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.GERMANY).format(Date())}")
        setPipeline(Stage.RECEIVED, 55, Str.s(R.string.st_html_complete), Str.s(R.string.st_html_received_mb, rawFinal.length() / 1_048_576.0))
        ExportForegroundService.ensureRunning(context)
        processingJob = scope.launch { process() }
    }

    /** Reads a local file / clipboard text into the session as its raw HTML. */
    fun onTextReceived(text: String, sourceLabel: String) {
        adoptDetectedUrl(text)
        val s = _session.value ?: return
        val f = File(sessionDir(s), "rawGoogleHtml.html")
        f.writeText(text, Charsets.UTF_8)
        log.i("HTML", "HTML aus $sourceLabel übernommen: ${text.length} Zeichen")
        onHtmlReceived(f, text.length.toLong(), HtmlChunkTransfer.sha256Hex(f), source = sourceLabel)
    }

    fun onBytesReceived(bytes: ByteArray, sourceLabel: String) {
        val (text, enc) = HtmlNormalizer.decodeBytes(bytes)
        adoptDetectedUrl(text)
        val s = _session.value ?: return
        val f = File(sessionDir(s), "rawGoogleHtml.html")
        f.writeText(text, Charsets.UTF_8)
        log.i("HTML", "Datei $sourceLabel gelesen: ${bytes.size} Bytes, erkannte Kodierung $enc")
        onHtmlReceived(f, text.length.toLong(), HtmlChunkTransfer.sha256Hex(f), source = sourceLabel, encoding = enc)
    }

    /** Local files / pasted HTML: use canonical or og:url as original URL when none is known. */
    private fun adoptDetectedUrl(text: String) {
        val s = _session.value ?: return
        if (s.originalUrl != null) return
        HtmlNormalizer.detectOriginalUrl(text)?.let { u ->
            log.i("HTML", "Original-URL aus dem Dokument erkannt (canonical/og:url): $u")
            _session.value = s.copy(originalUrl = u)
        }
    }

    private suspend fun process() {
        val s0 = _session.value ?: return
        val raw = s0.rawFile ?: return
        try {
            setPipeline(Stage.NORMALIZING, 58, Str.s(R.string.st_normalizing))
            val cfg = settings.current
            val t0 = System.currentTimeMillis()
            val processed = File(sessionDir(s0), "processedHtml.html")
            val url = s0.originalUrl ?: "https://localhost/"
            val result = HtmlNormalizer { log.i("Normalisierung", it) }.normalizeFile(raw, processed, url,
                HtmlNormalizer.Options(resolveRelativeUrls = cfg.resolveRelativeUrls, fixLazyImages = cfg.fixLazyImages))
            val meta = result.meta
            log.i("HTML", "processedHtml: ${result.outputBytes} Bytes (${System.currentTimeMillis() - t0} ms), Titel: ${meta.title ?: "–"}, Base URL: ${meta.baseUrl}${if (meta.hadBaseElement) " (aus <base>)" else ""}")
            log.i("HTML", "Bilder im Dokument: ${meta.imageCount}")
            _session.update { it?.copy(processedFile = processed, meta = meta) }
            setPipeline(Stage.RENDERING, 62, Str.s(R.string.st_rendering), Str.s(R.string.st_images_loading, meta.imageCount))
            startImageDownload()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.e("Pipeline", "Normalisierung fehlgeschlagen", e)
            setPipeline(Stage.ERROR, _pipeline.value.progress, Str.s(R.string.st_processing_failed), e.message, busy = false, error = e.message)
        }
    }

    private fun startImageDownload() {
        val s = _session.value ?: return
        val processed = s.processedFile ?: return
        imageJob?.cancel()
        imageJob = scope.launch {
            val doc = org.jsoup.Jsoup.parse(processed, "UTF-8", s.baseUrl)
            val refs = ResourceResolver.collectImages(doc, s.baseUrl).map { it.url }.filter { !it.startsWith("data:") || it.length > 200 }
            _session.update { it?.copy(imagesTotal = refs.size) }
            setPipeline(Stage.RESOURCES, 70, Str.s(R.string.st_images_loading, refs.size), null)
            val ua = withContext(Dispatchers.Main) { app.htmlcleaner.render.HtmlRenderer.userAgent(context) }
            val summary = images.downloadAll(refs, s.originalUrl, ua) { done, total, _, _ ->
                setPipeline(Stage.RESOURCES, 70 + (10 * done / total.coerceAtLeast(1)), Str.s(R.string.st_image_n_of_m, done, total), null)
            }
            _session.update { it?.copy(imagesOk = summary.ok.size, imagesFailed = summary.failed.size) }
            log.i("Bilder", "Bilder geladen: ${summary.ok.size} von ${refs.size}, fehlgeschlagen: ${summary.failed.size}")
            setPipeline(Stage.READY, 80, Str.s(R.string.st_ready_for_export),
                if (summary.failed.isEmpty()) Str.s(R.string.st_images_cached, summary.ok.size) else Str.s(R.string.st_images_cached_failed, summary.ok.size, summary.failed.size), busy = false)
            if (settings.current.autoExportAfterProcessing) {
                val c = settings.current
                val formats = buildSet { if (c.exportTxt) add(ExportManager.Format.TXT); if (c.exportPdf) add(ExportManager.Format.PDF); if (c.exportSdocx) add(ExportManager.Format.SDOCX) }
                if (formats.isNotEmpty()) startExport(formats)
            }
        }
    }

    fun onRendered(title: String?, millis: Long) {
        _session.update { it?.copy(renderedTitle = title ?: it.renderedTitle, renderMillis = millis) }
        log.i("Render", "Rendering abgeschlossen in $millis ms, Titel: ${title ?: "–"}")
    }

    fun startExport(formats: Set<ExportManager.Format>): Boolean {
        val s = _session.value ?: return false
        if (s.processedFile == null) return false
        ExportForegroundService.ensureRunning(context)
        scope.launch { exportManager.run(s, formats) }
        return true
    }

    fun cancelAll() {
        processingJob?.cancel(); imageJob?.cancel(); exportManager.cancel()
        _pipeline.value = PipelineState(Stage.IDLE, 0, Str.s(R.string.st_cancelled), busy = false)
    }

    /** „Zurücksetzen“: clears URL, HTML, temp images, preview and export state – not settings, logs, history or folders. */
    fun reset() {
        processingJob?.cancel(); imageJob?.cancel(); exportManager.cancel(); exportManager.resetState()
        _session.value?.let { File(workRoot, it.id).deleteRecursively() }
        images.clear()
        _session.value = null
        _pipeline.value = PipelineState()
        log.i("Session", "Zurückgesetzt")
    }

    /** Deletes temp folders of crashed/old sessions. */
    fun cleanupStale(keepCurrent: Boolean = true) {
        val cur = _session.value?.id
        workRoot.listFiles()?.forEach { f -> if (!(keepCurrent && f.name == cur)) f.deleteRecursively() }
        File(context.cacheDir, "images").takeIf { it.exists() && _session.value == null }?.deleteRecursively()
    }

    fun markExportFinished(state: PipelineState) { emit(state) }

    fun currentSession(): Session? = _session.value

    fun updateSession(transform: (Session) -> Session) = _session.update { it?.let(transform) }

    fun inputUriLabel(): String? = _session.value?.inputDocumentUri?.let { Uri.parse(it).lastPathSegment }
}
