package app.htmlcleaner.export

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.print.PdfPrintCallbacks
import android.print.PrintAttributes
import android.view.View
import android.webkit.WebView
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import app.htmlcleaner.core.DebugLogger
import app.htmlcleaner.core.PdfOrientation
import app.htmlcleaner.render.HtmlRenderer
import org.jsoup.Jsoup
import org.jsoup.nodes.Entities
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * PDF export of the completely rendered page via WebView.createPrintDocumentAdapter()
 * → a real, text-based vector PDF (selectable/searchable text, embedded images,
 * links, Chromium page breaks). A bitmap PDF is only produced as a logged
 * fallback if the print pipeline is unavailable on the device.
 */
class PdfExporter(private val context: Context, private val log: DebugLogger, private val renderer: HtmlRenderer) {

    data class Options(
        val orientation: PdfOrientation = PdfOrientation.PORTRAIT,
        val marginMm: Int = 10,
        val scalePercent: Int = 100,
        val header: Boolean = false,
        val showUrl: Boolean = true,
        val showDate: Boolean = true,
        val javaScript: Boolean = false,
        val blockTrackers: Boolean = true,
    )

    data class Result(val file: File, val pages: Int, val landscape: Boolean, val vector: Boolean)

    private class MeasurableWebView(ctx: Context) : WebView(ctx) {
        fun contentWidthPx() = computeHorizontalScrollRange()
        fun contentHeightPx() = computeVerticalScrollRange()
    }

    suspend fun export(
        processedHtml: File,
        baseUrl: String,
        title: String?,
        originalUrl: String?,
        out: File,
        options: Options,
        onProgress: (Int) -> Unit,
    ): Result {
        onProgress(5)
        val html = withContext(Dispatchers.IO) { buildPrintHtml(processedHtml, title, originalUrl, options) }
        onProgress(15)
        return withContext(Dispatchers.Main) {
            val wv = MeasurableWebView(context.applicationContext)
            try {
                val finished = CompletableDeferred<Unit>()
                renderer.configure(wv, options.javaScript, options.blockTrackers, openLinksExternally = false,
                    onPageFinished = { if (!finished.isCompleted) finished.complete(Unit) })
                val w = 1240; val h = 1754 // A4 @ 150 dpi – layout viewport for measuring
                wv.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
                wv.layout(0, 0, w, h)
                wv.settings.useWideViewPort = true
                renderer.load(wv, html, baseUrl)
                withTimeoutOrNull(90_000) { finished.await() } ?: log.w("PDF", "onPageFinished nicht innerhalb von 90 s – fahre fort")
                onProgress(40)
                // give images/fonts a moment; content is served from the local image cache
                delay(if (options.javaScript) 3500 else 1500)
                onProgress(55)

                val landscape = when (options.orientation) {
                    PdfOrientation.PORTRAIT -> false
                    PdfOrientation.LANDSCAPE -> true
                    PdfOrientation.AUTO -> {
                        val cw = wv.contentWidthPx()
                        val auto = cw > w * 1.15
                        log.i("PDF", "Automatische Ausrichtung: Inhaltsbreite $cw px bei $w px Viewport → ${if (auto) "Querformat" else "Hochformat"}")
                        auto
                    }
                }
                val media = if (landscape) PrintAttributes.MediaSize.ISO_A4.asLandscape() else PrintAttributes.MediaSize.ISO_A4.asPortrait()
                val mils = (options.marginMm * 1000 / 25.4).toInt()
                val attrs = PrintAttributes.Builder()
                    .setMediaSize(media)
                    .setResolution(PrintAttributes.Resolution("pdf", "pdf", 600, 600))
                    .setMinMargins(PrintAttributes.Margins(mils, mils, mils, mils))
                    .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
                    .build()

                val vector = runCatching { printVector(wv, attrs, out) }
                    .onFailure { log.e("PDF", "Druckpipeline nicht verfügbar – Rückfall auf Bild-PDF", it) }
                    .getOrNull()
                onProgress(90)
                val pages = if (vector != null) vector else {
                    printBitmapFallback(wv, out, landscape)
                }
                val verified = withContext(Dispatchers.IO) { countPages(out) }
                if (verified <= 0) throw IllegalStateException(app.htmlcleaner.core.Str.s(app.htmlcleaner.R.string.err_pdf_empty))
                onProgress(100)
                Result(out, verified, landscape, vector != null).also {
                    log.i("PDF", "PDF erstellt: ${out.length()} Bytes, $verified Seiten, ${if (landscape) "Querformat" else "Hochformat"}, ${if (vector != null) "Vektor/Text" else "Bild-Fallback"} (Adapter meldete ${pages} Seiten)")
                }
            } finally {
                wv.stopLoading()
                wv.destroy()
            }
        }
    }

    private suspend fun printVector(wv: WebView, attrs: PrintAttributes, out: File): Int {
        val adapter = wv.createPrintDocumentAdapter("HTMLCleaner")
        val pfd = ParcelFileDescriptor.open(out, ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE or ParcelFileDescriptor.MODE_READ_WRITE)
        val done = CompletableDeferred<Int>()
        try {
            PdfPrintCallbacks.print(adapter, attrs, pfd, object : PdfPrintCallbacks.Listener {
                override fun onSuccess(pageCount: Int) { done.complete(pageCount) }
                override fun onFailure(message: String) { done.completeExceptionally(IllegalStateException(message)) }
            })
            return withTimeout(180_000) { done.await() }
        } finally {
            runCatching { pfd.close() }
        }
    }

    /** Last-resort raster PDF (logged as such). */
    private fun printBitmapFallback(wv: MeasurableWebView, out: File, landscape: Boolean): Int {
        val pageW = if (landscape) 842 else 595
        val pageH = if (landscape) 595 else 842
        val viewW = wv.width
        val fullH = wv.contentHeightPx().coerceAtLeast(wv.height).coerceAtMost(40_000)
        wv.layout(0, 0, viewW, fullH)
        val scale = pageW.toFloat() / viewW
        val sliceH = (pageH / scale).toInt()
        val doc = PdfDocument()
        var y = 0; var n = 0
        while (y < fullH) {
            n++
            val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, n).create())
            val c: Canvas = page.canvas
            c.drawColor(Color.WHITE)
            c.scale(scale, scale)
            c.translate(0f, -y.toFloat())
            wv.draw(c)
            doc.finishPage(page)
            y += sliceH
        }
        out.outputStream().use { doc.writeTo(it) }
        doc.close()
        return n
    }

    fun countPages(file: File): Int = runCatching {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd -> PdfRenderer(pfd).use { it.pageCount } }
    }.getOrDefault(-1)

    private fun buildPrintHtml(processedHtml: File, title: String?, url: String?, o: Options): String {
        val doc = Jsoup.parse(processedHtml, "UTF-8", url ?: "")
        val scale = o.scalePercent / 100.0
        val css = buildString {
            if (o.scalePercent != 100) append("html{zoom:").append(scale).append(";}")
            append("img,svg,video{max-width:100%!important;height:auto;}")
            append("pre,code{white-space:pre-wrap!important;word-wrap:break-word;}")
            append("#hx-print-header{font:11px/1.35 sans-serif;color:#444;border-bottom:1px solid #bbb;padding:0 0 6px 0;margin:0 0 12px 0;word-break:break-all;}")
            append("#hx-print-header b{color:#111;font-size:12px;}")
        }
        doc.head().appendElement("style").attr("data-hx", "print").appendText(css)
        if (o.header || o.showUrl || o.showDate) {
            val parts = ArrayList<String>()
            if (o.header && !title.isNullOrBlank()) parts.add("<b>${Entities.escape(title)}</b>")
            if (o.showUrl && !url.isNullOrBlank()) parts.add(Entities.escape(url))
            if (o.showDate) parts.add(app.htmlcleaner.core.Str.s(app.htmlcleaner.R.string.pdf_exported_on,
                java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT, app.htmlcleaner.core.Str.locale()).format(Date())))
            if (parts.isNotEmpty()) doc.body().prependElement("div").attr("id", "hx-print-header").html(parts.joinToString("<br>"))
        }
        doc.outputSettings().prettyPrint(false).charset(Charsets.UTF_8)
        return doc.outerHtml()
    }
}
