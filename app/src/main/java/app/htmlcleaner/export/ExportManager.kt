package app.htmlcleaner.export

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import app.htmlcleaner.core.DebugLogger
import app.htmlcleaner.core.FileNames
import app.htmlcleaner.core.HistoryEntry
import app.htmlcleaner.core.HistoryManager
import app.htmlcleaner.core.OutputDirectoryManager
import app.htmlcleaner.core.PipelineState
import app.htmlcleaner.core.ProcessingRepository
import app.htmlcleaner.core.SdocxMode
import app.htmlcleaner.core.Session
import app.htmlcleaner.core.SettingsRepository
import app.htmlcleaner.core.Stage
import app.htmlcleaner.core.Str
import app.htmlcleaner.R
import app.htmlcleaner.render.HtmlRenderer
import org.jsoup.Jsoup
import java.io.File

/**
 * Runs the selected exports (TXT / PDF / SDOCX, any combination) for the
 * current session and saves them to the output folder.
 */
class ExportManager(
    private val context: Context,
    private val log: DebugLogger,
    private val settings: SettingsRepository,
    private val output: OutputDirectoryManager,
    private val history: HistoryManager,
    private val repoProvider: () -> ProcessingRepository,
) {
    enum class Format(val ext: String, val mime: String, val label: String) {
        TXT("txt", "text/plain", "TXT"),
        PDF("pdf", "application/pdf", "PDF"),
        SDOCX("sdocx", "application/octet-stream", "SDOCX"),
    }

    enum class ItemStatus { WAITING, RUNNING, DONE, FAILED, SKIPPED }

    data class ItemState(val status: ItemStatus = ItemStatus.WAITING, val percent: Int = 0, val message: String? = null, val savedAs: String? = null)

    data class State(
        val running: Boolean = false,
        val items: Map<Format, ItemState> = emptyMap(),
        val summary: String? = null,
        val targetLabel: String? = null,
        val hint: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    @Volatile private var job: Job? = null

    fun cancel() { job?.cancel() }
    fun resetState() { _state.value = State() }

    private fun item(f: Format, transform: (ItemState) -> ItemState) =
        _state.update { st -> st.copy(items = st.items + (f to transform(st.items[f] ?: ItemState()))) }

    suspend fun run(session: Session, formats: Set<Format>) = coroutineScope {
        job = coroutineContext[Job]
        val repo = repoProvider()
        val cfg = settings.current
        val ordered = Format.values().filter { it in formats }
        val processed = session.processedFile ?: return@coroutineScope
        val t0 = System.currentTimeMillis()
        val decision = output.decide(session.inputTreeUri)
        var hint: String? = null
        if (decision.reason == OutputDirectoryManager.Reason.DOWNLOADS_FALLBACK && session.inputTreeUri == null && !cfg.urlExportHintShown) {
            hint = Str.s(R.string.ex_hint_no_folder, "Download/${OutputDirectoryManager.FALLBACK_DIR}")
            settings.update { it.copy(urlExportHintShown = true) }
        }
        _state.value = State(running = true, items = ordered.associateWith { ItemState() }, targetLabel = output.describe(decision.target), hint = hint)
        log.i("Export", "Export gestartet: ${ordered.joinToString { it.label }} → ${output.describe(decision.target)} (Regel: ${decision.reason})")
        repo.beginExportRun()
        repo.setPipeline(Stage.EXPORTING, 80, Str.s(R.string.ex_preparing))

        val exportDir = File(repo.sessionDir(session), "export").apply { mkdirs() }
        val baseName = FileNames.baseName(session.renderedTitle, session.meta?.title, session.meta?.ogTitle, session.originalUrl)
        log.i("Export", "Dateiname: $baseName")
        val header = TextExporter.Header(session.bestTitle, session.meta?.author, session.meta?.published, session.originalUrl)
        val renderer = HtmlRenderer(log, repo.images)
        val ua = withContext(Dispatchers.Main) { HtmlRenderer.userAgent(context) }

        // DOM used for TXT/SDOCX: live DOM of the JS-rendered preview if JS is on, else the processed HTML
        val needsModel = Format.TXT in formats || (Format.SDOCX in formats && cfg.sdocxMode == SdocxMode.TEXT_AND_IMAGES)
        val domFile: File = if (needsModel && cfg.javaScriptEnabled) {
            val snap = runCatching { repo.domSnapshotProvider?.invoke() }.getOrNull()
            if (snap != null) { log.i("Export", "Text wird aus dem JavaScript-gerenderten DOM erzeugt"); snap }
            else { log.w("Export", "JavaScript-DOM nicht verfügbar – Text aus dem verarbeiteten HTML"); processed }
        } else processed
        val model: DocumentModel by lazy {
            val doc = Jsoup.parse(domFile, "UTF-8", session.baseUrl)
            DocumentModel.build(doc, session.baseUrl).also { log.i("Export", "Dokumentmodell: ${it.blocks.size} Blöcke, ${it.imageBlocks.size} Bilder") }
        }

        val saved = ArrayList<String>()
        val failures = ArrayList<String>()
        var pdfTemp: File? = null
        val weight = 15f / ordered.size.coerceAtLeast(1)

        fun overall(i: Int, pct: Int) = 80 + (weight * i + weight * pct / 100f).toInt()

        try {
            ordered.forEachIndexed { index, f ->
                item(f) { it.copy(status = ItemStatus.RUNNING, percent = 0) }
                val tf = System.currentTimeMillis()
                try {
                    val tmp = File(exportDir, "out.${f.ext}")
                    when (f) {
                        Format.TXT -> {
                            repo.setPipeline(Stage.EXPORTING, overall(index, 0), Str.s(R.string.ex_creating, f.label))
                            TextExporter().writeTo(tmp, model, header, TextExporter.Options(cfg.txtIncludeHeader, cfg.txtIncludeImageAlt, labels = TextExporter.Labels.localized()))
                            item(f) { it.copy(percent = 90) }
                        }
                        Format.PDF -> {
                            repo.setPipeline(Stage.EXPORTING, overall(index, 0), Str.s(R.string.ex_creating, f.label))
                            val r = PdfExporter(context, log, renderer).export(processed, session.baseUrl, session.bestTitle, session.originalUrl, tmp,
                                PdfExporter.Options(cfg.pdfOrientation, cfg.pdfMarginMm, cfg.pdfScalePercent, cfg.pdfHeader, cfg.pdfShowUrl, cfg.pdfShowDate, cfg.javaScriptEnabled, cfg.blockTrackers)) { p ->
                                item(f) { it.copy(percent = p) }
                                repo.setPipeline(Stage.EXPORTING, overall(index, p), Str.s(R.string.ex_creating, f.label), "$p %")
                            }
                            pdfTemp = File(exportDir, "pages.pdf").also { tmp.copyTo(it, overwrite = true) }
                            item(f) { it.copy(message = if (r.vector) Str.s(R.string.ex_pages, r.pages) else Str.s(R.string.ex_pages_image_pdf, r.pages)) }
                        }
                        Format.SDOCX -> {
                            repo.setPipeline(Stage.EXPORTING, overall(index, 0), Str.s(R.string.ex_creating, f.label))
                            var pdf = pdfTemp
                            if (cfg.sdocxMode == SdocxMode.PAGE_IMAGES && pdf == null) {
                                pdf = File(exportDir, "pages.pdf")
                                PdfExporter(context, log, renderer).export(processed, session.baseUrl, session.bestTitle, session.originalUrl, pdf,
                                    PdfExporter.Options(cfg.pdfOrientation, cfg.pdfMarginMm, cfg.pdfScalePercent, false, false, false, cfg.javaScriptEnabled, cfg.blockTrackers)) { p ->
                                    item(f) { it.copy(percent = p / 3) }
                                }
                            }
                            SdocxExporter(log, repo.images, exportDir).export(
                                cfg.sdocxMode, session.bestTitle ?: baseName,
                                if (cfg.sdocxMode == SdocxMode.TEXT_AND_IMAGES) model else null,
                                header, pdf, session.originalUrl, ua, tmp,
                            ) { p, msg ->
                                item(f) { it.copy(percent = p, message = msg) }
                                repo.setPipeline(Stage.EXPORTING, overall(index, p), Str.s(R.string.ex_creating, f.label), msg)
                            }
                        }
                    }
                    repo.setPipeline(Stage.EXPORTING, overall(index, 100).coerceAtMost(95), Str.s(R.string.ex_saving, f.label))
                    val w = output.write(decision.target, baseName, f.ext, f.mime, tmp)
                    tmp.delete()
                    saved.add(w.displayPath)
                    log.i("Export", "${f.label} gespeichert: ${w.displayPath} (${w.bytes} Bytes, ${System.currentTimeMillis() - tf} ms, URI ${w.uri})")
                    item(f) { it.copy(status = ItemStatus.DONE, percent = 100, savedAs = w.displayPath) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val msg = Str.s(R.string.ex_format_failed, f.label, e.message ?: e.javaClass.simpleName)
                    log.e("Export", msg, e)
                    failures.add(msg)
                    item(f) { it.copy(status = ItemStatus.FAILED, message = msg) }
                }
            }
        } catch (e: CancellationException) {
            _state.update { it.copy(running = false, summary = Str.s(R.string.ex_cancelled)) }
            repo.markExportFinished(PipelineState(Stage.READY, 80, Str.s(R.string.ex_cancelled), busy = false))
            throw e
        }

        val dt = System.currentTimeMillis() - t0
        val summary = when {
            failures.isEmpty() -> Str.plural(R.plurals.ex_saved_files, saved.size, saved.size)
            saved.isEmpty() -> Str.s(R.string.ex_failed)
            else -> Str.s(R.string.ex_saved_n_of_m, saved.size, ordered.size)
        }
        log.i("Export", "$summary (Exportdauer $dt ms)")
        _state.update { it.copy(running = false, summary = summary) }
        repo.markExportFinished(PipelineState(if (failures.isEmpty()) Stage.DONE else Stage.ERROR, 100, if (failures.isEmpty()) Str.s(R.string.st_done) else summary, summary, busy = false, error = failures.firstOrNull()))

        // history (+ optional local copy of the HTML)
        var cached: String? = null
        if (cfg.keepHtmlAfterExport) {
            runCatching {
                val name = "${session.id}.html"
                processed.copyTo(File(history.htmlDir, name), overwrite = true); cached = name
            }
        }
        history.add(HistoryEntry(
            id = System.currentTimeMillis(), title = session.bestTitle ?: baseName, url = session.originalUrl,
            timestamp = System.currentTimeMillis(), htmlBytes = session.rawBytes, formats = ordered.map { it.label },
            fileNames = saved, success = failures.isEmpty() && saved.isNotEmpty(), message = failures.firstOrNull() ?: summary, cachedHtml = cached,
        ))
        exportDir.deleteRecursively()
        log.flush()
    }
}
