package app.htmlcleaner.export

import app.htmlcleaner.R
import app.htmlcleaner.core.Str

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import app.htmlcleaner.core.DebugLogger
import app.htmlcleaner.core.ImageDownloader
import app.htmlcleaner.core.SdocxMode
import app.htmlcleaner.sdocx.SdocxBuilder
import app.htmlcleaner.sdocx.SdocxValidator
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * Samsung Notes export. Produces a real .sdocx container (never a renamed
 * file) and validates it structurally before reporting success.
 *
 *  - TEXT_AND_IMAGES: editable typed note – title, all text blocks in DOM order,
 *    images inline at their document position.
 *  - PAGE_IMAGES: visually exact – every page of the rendered PDF becomes an
 *    image inside the note.
 */
class SdocxExporter(private val log: DebugLogger, private val images: ImageDownloader, private val workDir: File) {

    data class Result(val file: File, val pages: Int, val images: Int, val characters: Int)

    suspend fun export(
        mode: SdocxMode,
        title: String,
        model: DocumentModel?,
        header: TextExporter.Header?,
        pdfForPages: File?,
        referer: String?,
        userAgent: String,
        out: File,
        onProgress: (Int, String) -> Unit,
    ): Result = withContext(Dispatchers.IO) {
        val imgDir = File(workDir, "sdocx_img").apply { deleteRecursively(); mkdirs() }
        val items = when (mode) {
            SdocxMode.TEXT_AND_IMAGES -> textItems(model ?: throw IllegalStateException("Kein Dokumentmodell"), header, referer, userAgent, imgDir, onProgress)
            SdocxMode.PAGE_IMAGES -> pageItems(pdfForPages ?: throw IllegalStateException(Str.s(R.string.err_pdf_missing)), imgDir, onProgress)
        }
        onProgress(80, Str.s(R.string.sd_writing))
        val info = out.outputStream().buffered().use { SdocxBuilder().build(title, items, it) }
        onProgress(92, Str.s(R.string.sd_checking))
        val v = SdocxValidator.validate(out)
        v.info.forEach { log.i("SDOCX", it) }
        if (!v.ok) {
            v.errors.forEach { log.e("SDOCX", it) }
            out.delete()
            throw IllegalStateException(Str.s(R.string.sd_invalid, v.errors.firstOrNull() ?: "?"))
        }
        imgDir.deleteRecursively()
        log.i("SDOCX", "Container gültig: ${info.pages} Seiten, ${info.paragraphs} Absätze, ${info.characters} Zeichen, ${info.images} Bilder (${info.mediaFiles} Mediendateien), ${info.bytesWritten} Bytes")
        onProgress(100, Str.s(R.string.sd_done))
        Result(out, info.pages, info.images, info.characters)
    }

    private suspend fun textItems(
        model: DocumentModel, header: TextExporter.Header?, referer: String?, ua: String, imgDir: File,
        onProgress: (Int, String) -> Unit,
    ): List<SdocxBuilder.Item> {
        val items = ArrayList<SdocxBuilder.Item>()
        header?.let { h ->
            val lines = listOfNotNull(
                h.author?.takeIf { it.isNotBlank() }?.let { "${Str.s(R.string.txt_author)}: $it" },
                h.date?.takeIf { it.isNotBlank() }?.let { "${Str.s(R.string.txt_date)}: $it" },
                h.url?.takeIf { it.isNotBlank() }?.let { "${Str.s(R.string.txt_source)}: $it" },
            )
            if (lines.isNotEmpty()) { items.add(SdocxBuilder.Item.Text(lines.joinToString("\n"), SdocxBuilder.Style.SMALL)); items.add(SdocxBuilder.Item.Text("")) }
        }
        val totalImages = model.imageBlocks.size
        var imgIndex = 0
        var prev: Block? = null
        for (b in model.blocks) {
            coroutineContext.ensureActive()
            val tight = (b is Block.ListItem && prev is Block.ListItem) || (b is Block.TableRow && prev is Block.TableRow)
            fun sep() { if (items.isNotEmpty() && !tight) items.add(SdocxBuilder.Item.Text("")) }
            when (b) {
                is Block.Heading -> { sep(); items.add(SdocxBuilder.Item.Text(b.text, when (b.level) { 1 -> SdocxBuilder.Style.H1; 2 -> SdocxBuilder.Style.H2; else -> SdocxBuilder.Style.H3 })) }
                is Block.Paragraph -> { sep(); items.add(SdocxBuilder.Item.Text(if (b.quoteDepth > 0) b.text.lines().joinToString("\n") { "❝ $it" } else b.text)) }
                is Block.ListItem -> { sep(); items.add(SdocxBuilder.Item.Text("    ".repeat(b.depth) + b.marker + " " + b.text)) }
                is Block.TableRow -> { sep(); items.add(SdocxBuilder.Item.Text(b.cells.joinToString("  |  "), if (b.header) SdocxBuilder.Style.H3 else SdocxBuilder.Style.NORMAL)) }
                is Block.Caption -> { sep(); items.add(SdocxBuilder.Item.Text(b.text, SdocxBuilder.Style.SMALL)) }
                is Block.Preformatted -> { sep(); items.add(SdocxBuilder.Item.Text(b.text)) }
                Block.Separator -> { sep(); items.add(SdocxBuilder.Item.Text("――――――――――")) }
                is Block.Image -> {
                    imgIndex++
                    onProgress(10 + 60 * imgIndex / totalImages.coerceAtLeast(1), Str.s(R.string.st_image_n_of_m, imgIndex, totalImages))
                    val prepared = runCatching { prepareImage(b.url, referer, ua, imgDir, imgIndex) }
                        .onFailure { log.w("SDOCX", "Bild $imgIndex konnte nicht übernommen werden: ${it.message} – Export wird ohne dieses Bild fortgesetzt.") }
                        .getOrNull()
                    if (prepared != null) { sep(); items.add(prepared) }
                }
            }
            prev = b
        }
        if (items.isEmpty()) items.add(SdocxBuilder.Item.Text(""))
        return items
    }

    /** Downloads (or reuses) an image and re-encodes it to PNG/JPEG ≤ 1080 px wide. */
    private fun prepareImage(url: String, referer: String?, ua: String, dir: File, n: Int): SdocxBuilder.Item.Image? {
        val cached = images.cached(url) ?: images.fetch(url, referer, ua)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(cached.file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IllegalStateException(Str.s(R.string.err_image_format, bounds.outMimeType ?: cached.mime ?: "?"))
        if (bounds.outWidth < 24 || bounds.outHeight < 24) return null // tracking pixel / icon
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= MAX_W) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
        var bmp = BitmapFactory.decodeFile(cached.file.absolutePath, opts) ?: throw IllegalStateException("Dekodierung fehlgeschlagen")
        if (bmp.width > MAX_W) {
            val h = (bmp.height.toLong() * MAX_W / bmp.width).toInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(bmp, MAX_W, h, true)
            if (scaled != bmp) bmp.recycle()
            bmp = scaled
        }
        val alpha = bmp.hasAlpha() && bounds.outMimeType != "image/jpeg"
        val out = File(dir, "img_$n." + if (alpha) "png" else "jpg")
        out.outputStream().use { o ->
            if (alpha) bmp.compress(Bitmap.CompressFormat.PNG, 100, o) else {
                // flatten onto white so JPEG has no black background
                bmp.compress(Bitmap.CompressFormat.JPEG, 90, o)
            }
        }
        val w = bmp.width; val h = bmp.height
        bmp.recycle()
        return SdocxBuilder.Item.Image(out, w, h, key = url)
    }

    private suspend fun pageItems(pdf: File, dir: File, onProgress: (Int, String) -> Unit): List<SdocxBuilder.Item> {
        val items = ArrayList<SdocxBuilder.Item>()
        ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { r ->
                for (i in 0 until r.pageCount) {
                    coroutineContext.ensureActive()
                    onProgress(10 + 60 * (i + 1) / r.pageCount, Str.s(R.string.sd_page_rendering, i + 1, r.pageCount))
                    r.openPage(i).use { page ->
                        val w = MAX_W
                        val h = (page.height.toLong() * w / page.width).toInt()
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        Canvas(bmp).drawColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        val f = File(dir, "page_${i + 1}.jpg")
                        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                        bmp.recycle()
                        items.add(SdocxBuilder.Item.Image(f, w, h))
                    }
                }
            }
        }
        return items
    }

    companion object { const val MAX_W = 1080 }
}
