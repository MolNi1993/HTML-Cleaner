package app.htmlcleaner.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Downloads the document's images into a local cache (cacheDir/work/images).
 * The renderer serves cached images from there, and the SDOCX exporter embeds
 * them. A failing image never aborts the whole export.
 */
class ImageDownloader(private val cacheDir: File, private val log: DebugLogger) {

    data class Cached(val url: String, val file: File, val mime: String?, val bytes: Long)
    data class Failure(val url: String, val reason: String)
    data class Summary(val ok: List<Cached>, val failed: List<Failure>)

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val index = ConcurrentHashMap<String, Cached>()

    fun cached(url: String): Cached? = index[url]?.takeIf { it.file.exists() }

    fun clear() {
        index.clear()
        cacheDir.listFiles()?.forEach { it.delete() }
    }

    suspend fun downloadAll(
        urls: List<String>,
        referer: String?,
        userAgent: String,
        onProgress: (done: Int, total: Int, url: String, ok: Boolean) -> Unit,
    ): Summary = withContext(Dispatchers.IO) {
        cacheDir.mkdirs()
        val total = urls.size
        val done = AtomicInteger(0)
        val sem = Semaphore(4)
        val ok = java.util.Collections.synchronizedList(ArrayList<Cached>())
        val failed = java.util.Collections.synchronizedList(ArrayList<Failure>())
        coroutineScope {
            urls.map { url ->
                async {
                    sem.withPermit {
                        ensureActive()
                        val r = runCatching { fetch(url, referer, userAgent) }
                        val n = done.incrementAndGet()
                        r.onSuccess { c -> ok.add(c); onProgress(n, total, url, true) }
                            .onFailure { e ->
                                failed.add(Failure(url, e.message ?: e.javaClass.simpleName))
                                log.w("Bilder", "Bild $n von $total konnte nicht geladen werden: ${shorten(url)} – ${e.message}. Export wird ohne dieses Bild fortgesetzt.")
                                onProgress(n, total, url, false)
                            }
                    }
                }
            }.awaitAll()
        }
        Summary(ok.toList(), failed.toList())
    }

    fun fetch(url: String, referer: String?, userAgent: String): Cached {
        index[url]?.takeIf { it.file.exists() }?.let { return it }
        val name = sha1(url)
        val target = File(cacheDir, name)
        if (url.startsWith("data:")) {
            val comma = url.indexOf(',')
            require(comma > 0) { "ungültige data-URL" }
            val header = url.substring(5, comma)
            val payload = url.substring(comma + 1)
            val bytes = if (header.endsWith(";base64")) Base64.getMimeDecoder().decode(payload) else java.net.URLDecoder.decode(payload.replace("+", "%2B"), "UTF-8").toByteArray()
            target.writeBytes(bytes)
            return Cached(url, target, header.substringBefore(';'), bytes.size.toLong()).also { index[url] = it }
        }
        val req = Request.Builder().url(url)
            .header("User-Agent", userAgent)
            .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
            .apply { if (referer != null) header("Referer", referer) }
            .build()
        var response = client.newCall(req).execute()
        var attempt = 1
        while (attempt < ATTEMPTS && (response.code == 429 || response.code == 503)) { // the server asks for patience
            val seconds = response.header("Retry-After")?.trim()?.toDoubleOrNull()?.takeIf { it > 0 } ?: (attempt * 1.5)
            response.close()
            Thread.sleep((seconds.coerceAtMost(5.0) * 1000).toLong())
            response = client.newCall(req).execute()
            attempt++
        }
        response.use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            val body = resp.body ?: throw IllegalStateException("leere Antwort")
            val tmp = File(cacheDir, "$name.part")
            var total = 0L
            body.byteStream().use { ins -> tmp.outputStream().use { out ->
                val buf = ByteArray(1 shl 16)
                while (true) { val n = ins.read(buf); if (n <= 0) break; out.write(buf, 0, n); total += n
                    if (total > MAX_IMAGE_BYTES) throw IllegalStateException("Bild größer als ${MAX_IMAGE_BYTES / 1_048_576} MB") }
            } }
            if (!tmp.renameTo(target)) { tmp.copyTo(target, overwrite = true); tmp.delete() }
            val mime = resp.header("Content-Type")?.substringBefore(';')?.trim()
            return Cached(url, target, mime, total).also { index[url] = it }
        }
    }

    private fun shorten(u: String) = if (u.length > 120) u.take(117) + "…" else u

    companion object {
        const val MAX_IMAGE_BYTES = 30L * 1024 * 1024
        private const val ATTEMPTS = 3
        fun sha1(s: String): String = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
