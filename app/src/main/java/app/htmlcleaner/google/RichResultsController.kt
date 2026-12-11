package app.htmlcleaner.google

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebChromeClient
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.ScriptHandler
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import app.htmlcleaner.core.DebugLogger
import org.json.JSONObject

/**
 * Owns the dedicated Google Rich Results WebView.
 *
 * Security model (spec §11):
 *  - the automation script and the WebMessage bridge are restricted to the
 *    origin https://search.google.com (AndroidX WebKit origin rules)
 *  - no global addJavascriptInterface is ever installed
 *  - navigation outside the allowed Google hosts stops the automation, removes
 *    the bridge and informs the user
 *  - the renderer WebView for foreign pages is a completely separate instance
 */
class RichResultsController(appContext: Context, private val log: DebugLogger) {

    sealed class NavEvent {
        data class PageStarted(val url: String) : NavEvent()
        data class PageFinished(val url: String) : NavEvent()
        data class MainFrameError(val url: String, val description: String) : NavEvent()
        data class BlockedNavigation(val url: String) : NavEvent()
        data class Phase(val phase: String, val url: String) : NavEvent()
    }

    private val contextWrapper = MutableContextWrapper(appContext)
    private var _webView: WebView? = null
    private val script: String = appContext.assets.open("rich_results_automation.js").bufferedReader().use { it.readText() }
    private var documentStartHandler: ScriptHandler? = null
    private var bridgeInstalled = false

    private val _events = MutableSharedFlow<NavEvent>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val events: SharedFlow<NavEvent> = _events.asSharedFlow()

    private val _currentUrl = MutableStateFlow("")
    val currentUrl: StateFlow<String> = _currentUrl.asStateFlow()
    private val _loadingProgress = MutableStateFlow(0)
    val loadingProgress: StateFlow<Int> = _loadingProgress.asStateFlow()

    val webViewOrNull: WebView? get() = _webView

    internal fun assertMainThread() {
        check(Looper.myLooper() == Looper.getMainLooper()) { "Google WebView must be accessed on the main thread" }
    }

    fun attachActivity(activity: Context) { assertMainThread(); contextWrapper.baseContext = activity }
    fun detachActivity(appContext: Context) { assertMainThread(); contextWrapper.baseContext = appContext.applicationContext }

    @SuppressLint("SetJavaScriptEnabled")
    fun webView(): WebView {
        assertMainThread()
        _webView?.let { return it }
        val wv = WebView(contextWrapper)
        wv.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        wv.settings.apply {
            javaScriptEnabled = true            // required by the Google tool itself
            domStorageEnabled = true
            databaseEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            setSupportZoom(true)
            mediaPlaybackRequiresUserGesture = true
            allowFileAccess = false
            allowContentAccess = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            cacheMode = WebSettings.LOAD_DEFAULT
        }
        CookieManager.getInstance().setAcceptCookie(true)
        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) { _loadingProgress.value = newProgress }
        }
        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url
                if (!request.isForMainFrame) return false
                if (isAllowedHost(url)) return false
                log.w("Google", "Navigation außerhalb erlaubter Google-Domains blockiert: ${url.host}")
                _events.tryEmit(NavEvent.BlockedNavigation(url.toString()))
                return true
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                _currentUrl.value = url
                val host = Uri.parse(url).host.orEmpty()
                if (!isAllowedHost(Uri.parse(url))) {
                    removeBridge(view)
                    _events.tryEmit(NavEvent.BlockedNavigation(url))
                } else if (host == GOOGLE_HOST) {
                    installBridge(view)
                }
                _events.tryEmit(NavEvent.PageStarted(url))
            }

            override fun onPageFinished(view: WebView, url: String) {
                _currentUrl.value = url
                if (Uri.parse(url).host == GOOGLE_HOST) injectScript(view)
                _events.tryEmit(NavEvent.PageFinished(url))
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                _currentUrl.value = url // SPA navigation (e.g. …/result?id=…)
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    log.e("Google", "Ladefehler ${error.errorCode}: ${error.description} (${request.url.host})")
                    _events.tryEmit(NavEvent.MainFrameError(request.url.toString(), error.description?.toString() ?: "Error ${error.errorCode}"))
                }
            }
        }
        // The bridge must exist before the first navigation so page scripts see it.
        installBridge(wv)
        installDocumentStartScript(wv)
        _webView = wv
        return wv
    }

    private fun installDocumentStartScript(wv: WebView) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            runCatching {
                documentStartHandler = WebViewCompat.addDocumentStartJavaScript(wv, "window.addEventListener('DOMContentLoaded',function(){$script});", setOf(GOOGLE_ORIGIN))
                log.d("Google", "Automationsskript als Document-Start-Skript (nur $GOOGLE_ORIGIN) registriert")
            }.onFailure { log.w("Google", "Document-Start-Skript nicht verfügbar", it) }
        }
    }

    private fun injectScript(view: WebView) {
        // Only ever evaluated on the trusted Google origin (checked by the caller).
        view.evaluateJavascript(script, null)
    }

    /** Re-injects the helper if the page was replaced (idempotent on the JS side). */
    fun ensureScript() {
        assertMainThread()
        val wv = _webView ?: return
        if (Uri.parse(wv.url ?: "").host == GOOGLE_HOST) injectScript(wv)
    }

    private fun installBridge(view: WebView) {
        if (bridgeInstalled || !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
        runCatching {
            WebViewCompat.addWebMessageListener(view, BRIDGE_NAME, setOf(GOOGLE_ORIGIN)) { _: WebView, message: WebMessageCompat, sourceOrigin: Uri, isMainFrame: Boolean, _: JavaScriptReplyProxy ->
                if (!isMainFrame || sourceOrigin.toString().trimEnd('/') != GOOGLE_ORIGIN) return@addWebMessageListener
                val data = message.data ?: return@addWebMessageListener
                runCatching {
                    val o = JSONObject(data)
                    if (o.optString("type") == "phase") {
                        val d = o.optJSONObject("data")
                        _events.tryEmit(NavEvent.Phase(d?.optString("phase") ?: "", d?.optString("url") ?: ""))
                    }
                }
            }
            bridgeInstalled = true
            log.d("Google", "WebMessage-Bridge aktiv (Origin-Beschränkung $GOOGLE_ORIGIN)")
        }.onFailure { log.w("Google", "WebMessage-Bridge konnte nicht installiert werden – Rückfall auf evaluateJavascript", it) }
    }

    private fun removeBridge(view: WebView) {
        if (!bridgeInstalled) return
        runCatching { WebViewCompat.removeWebMessageListener(view, BRIDGE_NAME) }
        bridgeInstalled = false
        log.i("Google", "Bridge deaktiviert (fremde Domain)")
    }

    fun load(url: String) { assertMainThread(); webView().loadUrl(url) }

    fun stopLoading() { assertMainThread(); _webView?.stopLoading() }

    fun destroy() {
        assertMainThread()
        _webView?.let { wv ->
            (wv.parent as? ViewGroup)?.removeView(wv)
            documentStartHandler?.let { runCatching { it.remove() } }
            removeBridge(wv)
            wv.stopLoading(); wv.loadUrl("about:blank"); wv.destroy()
        }
        _webView = null
        documentStartHandler = null
    }

    companion object {
        const val GOOGLE_HOST = "search.google.com"
        const val GOOGLE_ORIGIN = "https://search.google.com"
        const val BRIDGE_NAME = "HxBridge"
        const val RICH_RESULTS_URL = "https://search.google.com/test/rich-results"

        /** Google hosts the tool legitimately needs (consent, reCAPTCHA, account chooser). */
        private val ALLOWED = setOf(
            "search.google.com", "consent.google.com", "accounts.google.com", "www.google.com",
            "google.com", "support.google.com", "policies.google.com", "myaccount.google.com",
            "consent.youtube.com", "www.gstatic.com",
        )

        fun isAllowedHost(uri: Uri): Boolean {
            if (uri.scheme != "https") return uri.scheme == "about"
            val h = uri.host?.lowercase() ?: return false
            return h in ALLOWED || Regex("^(www\\.)?google\\.[a-z.]{2,6}$").matches(h) || Regex("^consent\\.google\\.[a-z.]{2,6}$").matches(h)
        }

        fun startUrl(language: String): String {
            val hl = when (language) {
                "de", "en" -> language
                else -> if (java.util.Locale.getDefault().language == "de") "de" else "en"
            }
            return "$RICH_RESULTS_URL?hl=$hl"
        }
    }
}
