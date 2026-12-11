package app.htmlcleaner

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import app.htmlcleaner.core.DebugLogger
import app.htmlcleaner.google.GoogleHtmlExtractor
import app.htmlcleaner.google.RichResultsAutomationEngine
import app.htmlcleaner.google.RichResultsController
import app.htmlcleaner.google.evalJs
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class GoogleAutomationInstrumentedTest {
    /** Reproduces the original Default-scope/Main-WebView mismatch without Google/network. */
    @Test fun extractionFromWorkerScopeKeepsExistingPageAndTransfersCompleteUnicodeHtml() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val log = DebugLogger(context)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = RichResultsController(context, log)
        val html = "<!doctype html><html><body>" + "Grüße 😀 αβ\n".repeat(40_000) + "</body></html>"
        val file = File(context.cacheDir, "automation-regression.html")
        val done = CompletableDeferred<RichResultsAutomationEngine.Outcome>()
        try {
            withContext(Dispatchers.Main) {
                val wv = controller.webView()
                assertEquals(Looper.getMainLooper(), wv.webViewLooper)
                val loaded = CompletableDeferred<Unit>()
                wv.webViewClient = object : android.webkit.WebViewClient() {
                    override fun onPageFinished(view: android.webkit.WebView, url: String) { loaded.complete(Unit) }
                }
                wv.loadDataWithBaseURL(RichResultsController.GOOGLE_ORIGIN + "/test/rich-results/result?id=fixture", "<html><body><textarea></textarea></body></html>", "text/html", "UTF-8", null)
                withTimeout(10_000) { loaded.await() }
                wv.evalJs("document.querySelector('textarea').value=" + JSONObject.quote(html))
                controller.ensureScript()
                val engine = RichResultsAutomationEngine(controller, GoogleHtmlExtractor(log), log, scope)
                val beforeUrl = wv.url
                engine.prepareExtraction("https://example.com/article", file) { done.complete(it) }
                assertEquals(beforeUrl, wv.url)
                engine.extractNow()
            }
            val outcome = withTimeout(30_000) { done.await() }
            assertEquals(html, outcome.extracted.file.readText())
            assertEquals(html.length.toLong(), outcome.extracted.chars)
            assertTrue(outcome.extracted.chunks > 1)
            assertTrue(outcome.extracted.verified)
        } finally {
            scope.cancel()
            withContext(Dispatchers.Main) { controller.destroy() }
            file.delete()
        }
    }
}
