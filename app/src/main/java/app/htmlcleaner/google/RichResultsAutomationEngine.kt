package app.htmlcleaner.google

import app.htmlcleaner.R
import app.htmlcleaner.core.Str

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import app.htmlcleaner.core.DebugLogger
import app.htmlcleaner.core.UrlInputManager
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder

/**
 * DOM-based state machine that drives the Google Rich Results Test:
 *
 *   open tool → insert URL → start test → wait for result → „Getestete Seite
 *   anzeigen“ → „HTML“ → read complete code → chunked transfer.
 *
 * Waiting is event-driven (MutationObserver → WebMessage bridge) with a 1 s
 * fallback check – no millisecond polling. Whenever Google needs the user
 * (consent, CAPTCHA) or an element cannot be found, the engine pauses, keeps
 * the WebView and all progress, and can resume or be continued manually.
 */
class RichResultsAutomationEngine(
    private val controller: RichResultsController,
    private val extractor: GoogleHtmlExtractor,
    private val log: DebugLogger,
    private val scope: CoroutineScope,
) {

    enum class Step(private val labelRes: Int, val progressFrom: Int, val progressTo: Int) {
        IDLE(R.string.stage_idle, 0, 0),
        OPEN(R.string.g_opening, 0, 5),
        FILL(R.string.g_fill, 5, 7),
        START(R.string.g_start, 7, 8),
        WAIT_RESULT(R.string.g_wait, 8, 15),
        OPEN_TESTED_PAGE(R.string.g_open_tested, 15, 25),
        OPEN_HTML(R.string.g_open_html, 25, 30),
        READ(R.string.g_read, 30, 40),
        TRANSFER(R.string.g_transfer, 40, 55),
        DONE(R.string.st_html_complete, 55, 55);

        val label: String get() = Str.s(labelRes)
    }

    enum class PauseKind { CAPTCHA, CONSENT, LOGIN, NOT_FOUND, GOOGLE_ERROR, NETWORK, TIMEOUT, FOREIGN_NAVIGATION, MANUAL, INTEGRITY }

    data class State(
        val running: Boolean = false,
        val step: Step = Step.IDLE,
        val message: String = "",
        val progress: Int = 0,               // overall 0..100 (Google part covers 0..55)
        val subProgress: Float? = null,
        val paused: PauseKind? = null,
        val pauseMessage: String? = null,
        val manualMode: Boolean = false,
        val phase: String = "",
    )

    data class Outcome(val extracted: GoogleHtmlExtractor.Extracted, val testedUrl: String)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var job: Job? = null
    private var targetUrl: String = ""
    private var outFile: File? = null
    private var chunkChars = 256 * 1024
    private var timeoutSec = 180
    private var language = "auto"
    private var onDone: ((Outcome) -> Unit)? = null
    private var resumeFrom: Step = Step.OPEN
    private val wake = Channel<Unit>(Channel.CONFLATED)
    @Volatile private var lastPhase = ""

    init {
        scope.launch(Dispatchers.Main.immediate) {
            controller.events.collect { ev ->
                when (ev) {
                    is RichResultsController.NavEvent.Phase -> { lastPhase = ev.phase; _state.value = _state.value.copy(phase = ev.phase); wake.trySend(Unit) }
                    is RichResultsController.NavEvent.BlockedNavigation -> {
                        if (_state.value.running) {
                            pause(PauseKind.FOREIGN_NAVIGATION, Str.s(R.string.g_blocked_nav, android.net.Uri.parse(ev.url).host ?: "?"))
                        }
                    }
                    is RichResultsController.NavEvent.MainFrameError -> { lastMainFrameError = ev.description; wake.trySend(Unit) }
                    else -> wake.trySend(Unit)
                }
            }
        }
    }

    @Volatile private var lastMainFrameError: String? = null

    fun configure(chunkSizeKiB: Int, timeoutSec: Int, language: String) {
        chunkChars = chunkSizeKiB.coerceIn(128, 512) * 1024
        this.timeoutSec = timeoutSec
        this.language = language
    }

    /** Full automatic run for [url]. */
    fun start(url: String, target: File, done: (Outcome) -> Unit) {
        controller.assertMainThread()
        _state.value = State()
        targetUrl = url; outFile = target; onDone = done
        resumeFrom = Step.OPEN
        launchFrom(Step.OPEN, manual = false)
    }

    /** Opens the tool for manual use; the URL (if any) is inserted but nothing is clicked. */
    fun openManual(url: String?, target: File, done: (Outcome) -> Unit) {
        controller.assertMainThread()
        targetUrl = url ?: ""; outFile = target; onDone = done
        job?.cancel()
        _state.value = State(running = false, step = Step.OPEN, message = Str.s(R.string.g_opening), manualMode = true)
        controller.load(RichResultsController.startUrl(language))
        if (!url.isNullOrBlank()) {
            job = scope.launch(Dispatchers.Main.immediate) {
                if (awaitPhase(setOf("start"), 45_000) != null) {
                    val r = JsResult.obj(controller.webView().evalJs("__hx.fillUrl(${JsResult.quote(url)})"))
                    log.i("Google", "Manueller Modus: URL eingefügt (${r?.optString("strategy")})")
                }
                _state.value = _state.value.copy(message = Str.s(R.string.g_manual_mode))
            }
        } else {
            _state.value = _state.value.copy(message = Str.s(R.string.g_manual_mode))
        }
    }

    fun retry() {
        val from = resumeFrom
        log.i("Google", "Erneuter Versuch ab Schritt „${from.label}“")
        launchFrom(from, manual = false)
    }

    fun continueManually() {
        job?.cancel()
        log.i("Google", "Benutzer fährt manuell fort")
        _state.value = _state.value.copy(running = false, paused = PauseKind.MANUAL, manualMode = true,
            pauseMessage = Str.s(R.string.g_manual_continue))
    }

    /** "HTML jetzt automatisch auslesen" – reads directly from the currently shown page. */
    fun extractNow() {
        launchFrom(Step.OPEN_HTML, manual = true)
    }

    /** Adopt a new output file without navigating away from an existing result. */
    fun prepareExtraction(url: String?, target: File, done: (Outcome) -> Unit) {
        controller.assertMainThread()
        targetUrl = url ?: ""
        outFile = target
        onDone = done
    }

    fun cancel() {
        job?.cancel(); job = null
        controller.stopLoading()
        _state.value = State(message = Str.s(R.string.st_cancelled))
        log.i("Google", "Automatisierung abgebrochen")
    }

    private fun launchFrom(step: Step, manual: Boolean) {
        controller.assertMainThread()
        job?.cancel()
        _state.value = _state.value.copy(running = true, paused = null, pauseMessage = null, manualMode = manual || _state.value.manualMode && step == Step.OPEN_HTML)
        // The repository scope uses Default for file work. Every WebView operation,
        // including creation, URL reads and script reinjection, belongs on Main.
        job = scope.launch(Dispatchers.Main.immediate) {
            try {
                run(step)
            } catch (e: CancellationException) {
                throw e
            } catch (e: NetworkException) {
                pause(PauseKind.NETWORK, Str.s(R.string.g_network, e.message ?: "?"))
            } catch (e: GoogleHtmlExtractor.ExtractionException) {
                log.e("Google", "Auslesen fehlgeschlagen: ${e.message}")
                e.dump?.let { log.w("Google", "DOM-Snapshot: ${it.toString().take(6000)}") }
                pause(if (e.integrity) PauseKind.INTEGRITY else PauseKind.NOT_FOUND, e.message ?: Str.s(R.string.g_read_failed))
            } catch (e: Exception) {
                log.e("Google", "Unerwarteter Fehler in der Automatisierung", e)
                pause(PauseKind.GOOGLE_ERROR, e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private fun update(step: Step, message: String = step.label, fraction: Float = 0f, sub: Float? = null) {
        val p = step.progressFrom + ((step.progressTo - step.progressFrom) * fraction.coerceIn(0f, 1f)).toInt()
        _state.value = _state.value.copy(running = true, step = step, message = message, progress = p, subProgress = sub)
    }

    private suspend fun pause(kind: PauseKind, message: String) {
        resumeFrom = _state.value.step.takeIf { it != Step.IDLE && it != Step.DONE } ?: Step.OPEN
        _state.value = _state.value.copy(running = false, paused = kind, pauseMessage = message, message = Str.s(R.string.st_paused))
        log.w("Google", "Automatisierung pausiert (${kind.name}): $message")
        if (kind == PauseKind.NOT_FOUND || kind == PauseKind.TIMEOUT) dumpDom()
    }

    private suspend fun dumpDom() {
        val wv = controller.webViewOrNull ?: return
        val d = wv.evalJs("window.__hx ? JSON.stringify(__hx.dump()) : 'kein Hilfsskript'")
        log.w("Google", "DOM-Snapshot relevanter Elemente: ${JsResult.string(d)?.take(8000) ?: d}")
    }

    private suspend fun status(): JSONObject? {
        val current = android.net.Uri.parse(controller.currentUrl.value)
        if (current.host?.startsWith("consent.google.") == true) return JSONObject().put("phase", "consent")
        if (current.host in setOf("www.google.com", "google.com") && current.path?.startsWith("/sorry") == true) {
            return JSONObject().put("phase", "captcha")
        }
        if (current.host?.startsWith("accounts.google.") == true) return JSONObject().put("phase", "foreign")
        val wv = controller.webViewOrNull ?: return null
        controller.ensureScript()
        return JsResult.obj(wv.evalJs("window.__hx ? __hx.status() : null", 8_000))
    }

    /** Waits until the page reaches one of [phases]; wakes on bridge events and every second. */
    private suspend fun awaitPhase(phases: Set<String>, timeoutMs: Long, onTick: (suspend (String, Long) -> Unit)? = null): String? {
        val start = System.currentTimeMillis()
        return withTimeoutOrNull(timeoutMs) {
            while (true) {
                val s = status()
                val p = s?.optString("phase") ?: ""
                if (p.isNotEmpty() && p != lastPhase) { lastPhase = p; _state.value = _state.value.copy(phase = p) }
                if (p in phases) return@withTimeoutOrNull p
                onTick?.invoke(p, System.currentTimeMillis() - start)
                withTimeoutOrNull(1_000) { wake.receive() }
            }
            @Suppress("UNREACHABLE_CODE") null
        }
    }

    private suspend fun handleBlockingPhase(p: String): Boolean {
        when (p) {
            "captcha" -> {
                pause(PauseKind.CAPTCHA, Str.s(R.string.g_captcha))
                waitForUserThenResume(); return true
            }
            "consent" -> {
                pause(PauseKind.CONSENT, Str.s(R.string.g_consent))
                waitForUserThenResume(); return true
            }
            "login" -> { waitForLogin(); return true }
        }
        return false
    }

    /** Google wants a sign-in for the test. When the user comes back from the sign-in page, the test starts again. */
    private suspend fun waitForLogin() {
        pause(PauseKind.LOGIN, Str.s(R.string.g_login))
        resumeFrom = Step.OPEN
        while (awaitPhase(setOf("foreign"), 60_000) == null) Unit
        while (awaitPhase(setOf("start", "running", "result", "result-loading", "panel", "login", "error"), 60_000) == null) Unit
        log.i("Google", "Zurück von der Anmeldung – der Test beginnt neu")
        _state.value = _state.value.copy(paused = null, pauseMessage = null, running = true)
        run(Step.OPEN)
    }

    /** After CAPTCHA/consent: watch (1 s) until the tool is usable again, then continue. */
    private suspend fun waitForUserThenResume() {
        val resume = resumeFrom
        while (true) {
            val p = awaitPhase(setOf("start", "running", "result", "result-loading", "panel"), 5_000)
            if (p != null) {
                log.i("Google", "Manuelle Aktion abgeschlossen (Phase $p) – Automatisierung wird fortgesetzt")
                _state.value = _state.value.copy(paused = null, pauseMessage = null, running = true)
                run(when (p) {
                    "panel" -> Step.OPEN_HTML
                    "result" -> Step.OPEN_TESTED_PAGE
                    "running", "result-loading" -> Step.WAIT_RESULT
                    // Do not reopen the tool after consent: that would discard the
                    // user action and can send the workflow back into the same dialog.
                    else -> if (resume == Step.OPEN) Step.FILL else resume
                })
                return
            }
        }
    }

    private suspend fun run(from: Step) {
        val wv = controller.webView()
        var step = from
        while (true) {
            when (step) {
                Step.OPEN -> {
                    update(Step.OPEN)
                    lastMainFrameError = null
                    val url = RichResultsController.startUrl(language)
                    log.i("Google", "Öffne $url")
                    controller.load(url)
                    val p = awaitPhase(setOf("start", "captcha", "consent"), 45_000) { _, ms ->
                        lastMainFrameError?.let { throw NetworkException(it) }
                        update(Step.OPEN, Step.OPEN.label, (ms / 15_000f).coerceAtMost(0.9f))
                    }
                    if (p == null) { pause(PauseKind.TIMEOUT, Str.s(R.string.g_load_timeout)); return }
                    if (handleBlockingPhase(p)) return
                    log.i("Google", "Rich Results geladen")
                    step = Step.FILL
                }
                Step.FILL -> {
                    update(Step.FILL)
                    val r = JsResult.obj(wv.evalJs("__hx.fillUrl(${JsResult.quote(targetUrl)})"))
                    if (r == null || !r.optBoolean("ok")) {
                        pause(PauseKind.NOT_FOUND, Str.s(R.string.g_no_url_field, r?.optString("reason") ?: "?"))
                        return
                    }
                    log.i("Google", "URL-Eingabefeld gefunden (Strategie: ${r.optString("strategy")})")
                    log.i("Google", "URL eingefügt")
                    update(Step.FILL, Step.FILL.label, 1f)
                    step = Step.START
                }
                Step.START -> {
                    update(Step.START)
                    var enabled = false
                    for (i in 0 until 6) {
                        val s = status()
                        val b = s?.optJSONObject("testButton")
                        if (b != null && !b.optBoolean("disabled")) { enabled = true; log.i("Google", "Test-Button gefunden (Strategie: ${b.optString("strategy")}, „${b.optString("text")}“)"); break }
                        delay(700)
                    }
                    if (!enabled) log.w("Google", "Test-Button nicht aktiv – versuche dennoch zu starten")
                    val c = JsResult.obj(wv.evalJs("__hx.clickTest()"))
                    log.i("Google", "Test gestartet: ${c?.toString()}")
                    var p = awaitPhase(setOf("running", "result", "result-loading", "panel", "captcha", "consent", "login", "error"), 12_000)
                    if (p == null) {
                        log.w("Google", "Keine Reaktion auf Klick – Fallback 1: Enter im Eingabefeld")
                        wv.evalJs("__hx.submitWithEnter()")
                        p = awaitPhase(setOf("running", "result", "result-loading", "panel", "captcha", "consent", "login", "error"), 10_000)
                    }
                    if (p == null) {
                        log.w("Google", "Keine Reaktion – Fallback 2: Test über den URL-Parameter starten")
                        controller.load(RichResultsController.startUrl(language) + "&url=" + URLEncoder.encode(targetUrl, "UTF-8"))
                        p = awaitPhase(setOf("result", "result-loading", "panel", "captcha", "consent", "login", "error"), 25_000)
                        if (p == null) {
                            val st = status()
                            if (st?.optJSONObject("testButton")?.optBoolean("disabled") == false) {
                                wv.evalJs("__hx.fillUrl(${JsResult.quote(targetUrl)})"); delay(600); wv.evalJs("__hx.clickTest()")
                            }
                            p = awaitPhase(setOf("running", "result", "result-loading", "panel", "captcha", "consent", "login", "error"), 12_000)
                        }
                    }
                    if (p == null) { pause(PauseKind.NOT_FOUND, Str.s(R.string.g_start_failed)); return }
                    if (handleBlockingPhase(p)) return
                    if (p == "error") { googleError(); return }
                    step = Step.WAIT_RESULT
                }
                Step.WAIT_RESULT -> {
                    update(Step.WAIT_RESULT)
                    val t0 = System.currentTimeMillis()
                    val p = awaitPhase(setOf("result", "panel", "captcha", "consent", "login", "error"), timeoutSec * 1000L) { _, ms ->
                        update(Step.WAIT_RESULT, Str.s(R.string.g_wait_s, ms / 1000), (ms / 60_000f).coerceAtMost(0.95f))
                    }
                    if (p == null) { pause(PauseKind.TIMEOUT, Str.s(R.string.g_no_result, timeoutSec)); return }
                    if (handleBlockingPhase(p)) return
                    if (p == "error") { googleError(); return }
                    log.i("Google", "Ergebnis erkannt nach ${(System.currentTimeMillis() - t0) / 1000} s")
                    update(Step.WAIT_RESULT, Str.s(R.string.g_result_found), 1f)
                    step = if (p == "panel") Step.OPEN_HTML else Step.OPEN_TESTED_PAGE
                }
                Step.OPEN_TESTED_PAGE -> {
                    update(Step.OPEN_TESTED_PAGE)
                    var opened = false
                    for (attempt in 1..3) {
                        val r = JsResult.obj(wv.evalJs("__hx.openTestedPage()"))
                        if (r?.optBoolean("ok") == true) log.i("Google", "„Getestete Seite anzeigen“ gefunden (Strategie: ${r.optString("strategy")}) – geöffnet")
                        if (awaitPhase(setOf("panel"), 8_000) != null) { opened = true; break }
                        log.w("Google", "Seitenleiste nicht erschienen (Versuch $attempt)")
                    }
                    if (!opened) { pause(PauseKind.NOT_FOUND, Str.s(R.string.g_tested_not_found)); return }
                    step = Step.OPEN_HTML
                }
                Step.OPEN_HTML -> {
                    update(Step.OPEN_HTML)
                    controller.ensureScript()
                    val r = JsResult.obj(wv.evalJs("window.__hx && __hx.openHtmlTab()"))
                    if (r?.optBoolean("ok") == true) log.i("Google", "HTML-Tab gefunden (Strategie: ${r.optString("strategy")}) – geöffnet")
                    else log.w("Google", "HTML-Tab nicht gefunden – versuche, den angezeigten Code direkt zu lesen")
                    delay(1200)
                    step = Step.READ
                }
                Step.READ, Step.TRANSFER -> {
                    update(Step.READ)
                    val target = outFile ?: throw IllegalStateException("Kein Zielpfad")
                    // In manual mode the user may have tested another address than the one from the URL field.
                    val shown = status()?.optJSONObject("input")?.optString("value").orEmpty()
                        .let { (UrlInputManager.normalize(it) as? UrlInputManager.Result.Valid)?.url }
                    val extracted = extractor.extract(
                        wv, target, chunkChars,
                        onStatus = { msg -> update(Step.READ, msg, 0.5f) },
                        onProgress = { i, n, _ -> update(Step.TRANSFER, Str.s(R.string.g_block_n_of_m, i, n), i / n.toFloat(), i / n.toFloat()) },
                    )
                    update(Step.DONE, Step.DONE.label, 1f)
                    _state.value = _state.value.copy(running = false)
                    log.i("Google", "Rekonstruktion erfolgreich")
                    onDone?.invoke(Outcome(extracted, shown ?: targetUrl))
                    return
                }
                Step.IDLE, Step.DONE -> return
            }
        }
    }

    private suspend fun googleError() {
        val s = status()
        val msg = s?.optString("error")?.takeIf { it.isNotBlank() } ?: Str.s(R.string.g_error_generic)
        pause(PauseKind.GOOGLE_ERROR, Str.s(R.string.g_test_failed, msg))
        resumeFrom = Step.OPEN // the message stays on the page
    }

    private class NetworkException(msg: String) : Exception(msg)
}
