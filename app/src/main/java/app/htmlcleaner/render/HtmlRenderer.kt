package app.htmlcleaner.render

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import app.htmlcleaner.core.DebugLogger
import app.htmlcleaner.core.ImageDownloader
import java.io.ByteArrayInputStream
import java.io.FileInputStream
import java.util.concurrent.atomic.AtomicInteger

/**
 * Local HTML viewer: the complete HTML document is handed to a separate WebView via
 * loadDataWithBaseURL(originalUrl, …) and rendered as a real web page.
 *
 * - JavaScript is off by default (content already in the HTML stays visible)
 * - images, CSS and web fonts are loaded; cached images are served locally
 * - known ad/analytics/tracking hosts are blocked at request level only –
 *   the DOM is never modified based on CSS classes
 */
class HtmlRenderer(private val log: DebugLogger, private val images: ImageDownloader?) {

    data class Stats(val requests: Int, val blocked: Int, val fromCache: Int, val failed: Int)

    private val requests = AtomicInteger()
    private val blocked = AtomicInteger()
    private val fromCache = AtomicInteger()
    private val failed = AtomicInteger()

    fun stats() = Stats(requests.get(), blocked.get(), fromCache.get(), failed.get())
    fun resetStats() { requests.set(0); blocked.set(0); fromCache.set(0); failed.set(0) }

    @SuppressLint("SetJavaScriptEnabled")
    fun configure(
        webView: WebView,
        javaScript: Boolean,
        blockTrackers: Boolean,
        openLinksExternally: Boolean,
        onPageStarted: (() -> Unit)? = null,
        onPageFinished: ((String?) -> Unit)? = null,
    ) {
        webView.settings.apply {
            javaScriptEnabled = javaScript
            domStorageEnabled = javaScript
            loadsImagesAutomatically = true
            blockNetworkImage = false
            blockNetworkLoads = false
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            setSupportZoom(true)
            allowFileAccess = false
            allowContentAccess = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            mediaPlaybackRequiresUserGesture = true
            textZoom = 100
        }
        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val url = request.url
                val scheme = url.scheme ?: return null
                if (scheme != "http" && scheme != "https") return null
                requests.incrementAndGet()
                if (blockTrackers && isTracker(url)) {
                    blocked.incrementAndGet()
                    return WebResourceResponse("text/plain", "utf-8", 204, "No Content", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                }
                val cached = images?.cached(url.toString())
                if (cached != null) {
                    fromCache.incrementAndGet()
                    return WebResourceResponse(cached.mime ?: guessMime(url.toString()), null, 200, "OK",
                        mapOf("Access-Control-Allow-Origin" to "*", "Cache-Control" to "max-age=3600"), FileInputStream(cached.file))
                }
                return null
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return false
                if (openLinksExternally && request.hasGesture()) {
                    runCatching {
                        view.context.startActivity(Intent(Intent.ACTION_VIEW, request.url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
                // Never navigate the renderer away from the local document.
                return true
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) { onPageStarted?.invoke() }
            override fun onPageFinished(view: WebView, url: String?) { onPageFinished?.invoke(view.title) }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (!request.isForMainFrame) {
                    failed.incrementAndGet()
                    log.d("Render", "Ressource fehlgeschlagen: ${request.url.host}${request.url.path?.take(60)} – ${error.description}")
                }
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
                if (!request.isForMainFrame && errorResponse.statusCode >= 400) failed.incrementAndGet()
            }
        }
    }

    fun load(webView: WebView, html: String, baseUrl: String) {
        resetStats()
        webView.loadDataWithBaseURL(baseUrl, html, "text/html", "UTF-8", baseUrl)
    }

    companion object {
        /** Request-level block list (ads, analytics, tracking, ad auctions). */
        private val TRACKER_SUFFIXES = listOf(
            "doubleclick.net", "googlesyndication.com", "googleadservices.com", "google-analytics.com",
            "googletagmanager.com", "googletagservices.com", "adservice.google.com", "adsystem.com",
            "amazon-adsystem.com", "criteo.com", "criteo.net", "taboola.com", "outbrain.com", "scorecardresearch.com",
            "chartbeat.com", "chartbeat.net", "hotjar.com", "facebook.net", "connect.facebook.net", "adnxs.com",
            "rubiconproject.com", "pubmatic.com", "openx.net", "smartadserver.com", "yieldlab.net", "ioam.de",
            "xiti.com", "quantserve.com", "moatads.com", "adform.net", "casalemedia.com", "teads.tv",
            "bidswitch.net", "3lift.com", "sharethrough.com", "indexww.com", "adsrvr.org", "mathtag.com",
            "demdex.net", "omtrdc.net", "krxd.net", "bluekai.com", "exelator.com", "everesttech.net",
            "cxense.com", "permutive.com", "permutive.app", "tiqcdn.com", "sourcepoint.com", "privacy-mgmt.com",
            "consensu.org", "cookielaw.org", "onetrust.com", "usercentrics.eu", "consentmanager.net", "didomi.io",
            "trustarc.com", "ad.gt", "adition.com", "emetriq.de", "theadex.com", "stroeerdigitalgroup.de",
            "nativendo.de", "seedtag.com", "gumgum.com", "yieldlove.com", "adup-tech.com", "plista.com",
            "ligatus.com", "bing.com/action", "clarity.ms", "newrelic.com", "nr-data.net", "segment.io",
            "segment.com", "mixpanel.com", "amplitude.com", "matomo.cloud", "etracker.com", "webtrekk.net",
            "wt-safetag.com", "mapp.com", "piano.io", "tinypass.com", "cxense.com", "branch.io", "adjust.com",
            "appsflyer.com", "pinimg.com/ct", "ads-twitter.com", "analytics.twitter.com", "static.ads-twitter.com",
            "snap.licdn.com", "px.ads.linkedin.com", "tiktok.com/i18n/pixel", "analytics.tiktok.com",
        )

        fun isTracker(uri: Uri): Boolean {
            val host = uri.host?.lowercase() ?: return false
            val hp = host + (uri.path ?: "")
            return TRACKER_SUFFIXES.any { s ->
                if (s.contains('/')) hp.contains(s) else host == s || host.endsWith(".$s")
            }
        }

        fun guessMime(url: String): String {
            val u = url.substringBefore('?').lowercase()
            return when {
                u.endsWith(".png") -> "image/png"
                u.endsWith(".gif") -> "image/gif"
                u.endsWith(".webp") -> "image/webp"
                u.endsWith(".svg") -> "image/svg+xml"
                u.endsWith(".avif") -> "image/avif"
                else -> "image/jpeg"
            }
        }

        fun userAgent(context: Context): String = runCatching { WebSettings.getDefaultUserAgent(context) }
            .getOrDefault("Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Mobile Safari/537.36")
            .replace("; wv", "")
    }
}
