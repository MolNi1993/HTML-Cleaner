package app.htmlcleaner

import android.webkit.WebView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import app.htmlcleaner.core.DebugLogger
import app.htmlcleaner.core.HtmlNormalizer
import app.htmlcleaner.core.PdfOrientation
import app.htmlcleaner.export.PdfExporter
import app.htmlcleaner.google.JsResult
import app.htmlcleaner.google.evalJs
import app.htmlcleaner.render.HtmlRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Device/emulator tests: WebView rendering, very large documents and the
 * WebView → PDF print pipeline. Run with `./gradlew connectedDebugAndroidTest`.
 */
@RunWith(AndroidJUnit4::class)
class RenderAndPdfInstrumentedTest {

    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val log = DebugLogger(ctx)

    private fun bigHtml(mb: Int): String = buildString {
        append("<!DOCTYPE html><html><head><meta charset=utf-8><title>Große Seite</title></head><body>")
        var i = 0
        while (length < mb * 1_048_576) { append("<p>Absatz ${i++}: Grüße „Zitat“ äöüß 😀 ").append("x".repeat(60)).append("</p>") }
        append("<p id=last>ENDE</p></body></html>")
    }

    private suspend fun render(html: String, js: Boolean): WebView = withContext(Dispatchers.Main) {
        val wv = WebView(ctx)
        val done = CompletableDeferred<Unit>()
        HtmlRenderer(log, null).configure(wv, js, true, false, onPageFinished = { done.complete(Unit) })
        wv.layout(0, 0, 1080, 1920)
        HtmlRenderer(log, null).load(wv, html, "https://www.example.com/artikel/")
        withTimeout(120_000) { done.await() }
        wv
    }

    @Test
    fun rendersCompleteDocumentIncludingHiddenAndNoscriptContent() = runBlocking {
        val html = "<html><head><title>T</title></head><body><div style='display:none'>versteckt</div><noscript><p id=n>noscript</p></noscript><p>sichtbar</p></body></html>"
        val wv = render(html, js = false)
        withContext(Dispatchers.Main) {
            assertEquals("T", wv.title)
            wv.settings.javaScriptEnabled = true // only to inspect the DOM
        }
        val body = JsResult.string(wv.evalJs("document.body.textContent"))!!
        assertTrue(body.contains("versteckt")); assertTrue(body.contains("sichtbar"))
        withContext(Dispatchers.Main) { wv.destroy() }
    }

    @Test
    fun rendersVeryLargeDocuments() = runBlocking {
        for (mb in listOf(1, 5, 10, 20)) {
            val wv = render(bigHtml(mb), js = true)
            val last = JsResult.string(wv.evalJs("document.getElementById('last').textContent"))
            assertEquals("ENDE", last)
            withContext(Dispatchers.Main) { wv.destroy() }
        }
    }

    @Test
    fun exportsTextBasedPdf() = runBlocking {
        val dir = File(ctx.cacheDir, "itest").apply { mkdirs() }
        val processed = File(dir, "p.html")
        HtmlNormalizer().normalizeString(bigHtml(1), "UTF-8", processed, "https://www.example.com/")
        val out = File(dir, "out.pdf")
        val r = PdfExporter(ctx, log, HtmlRenderer(log, null)).export(processed, "https://www.example.com/", "Große Seite", "https://www.example.com/", out,
            PdfExporter.Options(orientation = PdfOrientation.PORTRAIT)) { }
        assertTrue(r.pages > 1)
        assertTrue(r.vector)
        val head = out.inputStream().use { val b = ByteArray(5); it.read(b); String(b) }
        assertEquals("%PDF-", head)
    }
}
