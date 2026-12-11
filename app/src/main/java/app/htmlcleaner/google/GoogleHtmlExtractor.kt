package app.htmlcleaner.google

import app.htmlcleaner.R
import app.htmlcleaner.core.Str

import android.webkit.WebView
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.htmlcleaner.core.DebugLogger
import app.htmlcleaner.core.HtmlChunkTransfer
import org.json.JSONObject
import java.io.File

/**
 * Reads the complete HTML shown under „Getestete Seite anzeigen → HTML“
 * directly from the Google WebView – never via the Android clipboard – and
 * transfers it in chunks (128–512 KiB) into a temp file with SHA-256 and
 * length verification.
 */
class GoogleHtmlExtractor(private val log: DebugLogger) {

    data class Extracted(
        val file: File,
        val chars: Long,
        val bytes: Long,
        val chunks: Int,
        val chunkSize: Int,
        val sha256: String,
        val jsSha256: String?,
        val source: String,
        val verified: Boolean,
    )

    class ExtractionException(message: String, val dump: JSONObject? = null, val integrity: Boolean = false) : Exception(message)

    /**
     * @param onProgress (chunkIndex 1-based, chunkCount, bytesSoFar)
     */
    suspend fun extract(
        webView: WebView,
        target: File,
        chunkSizeChars: Int,
        onStatus: (String) -> Unit,
        onProgress: (Int, Int, Long) -> Unit,
    ): Extracted {
        onStatus(Str.s(R.string.g_search_code))
        // Wait until the editor has the full document (length stable for two checks).
        var lastLen = -1
        var stable = 0
        var probe: JSONObject? = null
        for (attempt in 0 until 25) {
            probe = JsResult.obj(webView.evalJs("window.__hx && __hx.probeCode()"))
            val best = probe?.optJSONObject("best")
            val len = best?.optInt("length", -1) ?: -1
            if (best == null && probe?.optBoolean("copyAvailable") == true) break
            if (best != null && best.optBoolean("htmlLike") && len > 0) {
                if (len == lastLen) stable++ else stable = 0
                lastLen = len
                if (stable >= 1) break
            }
            delay(800)
        }
        log.i("Google", "Code-Container: ${probe?.toString()?.take(600)}")
        val best = probe?.optJSONObject("best")
        if (best == null && probe?.optBoolean("copyAvailable") != true) {
            val dump = JsResult.obj(webView.evalJs("window.__hx && __hx.dump()"))
            throw ExtractionException(Str.s(R.string.g_no_code), dump)
        }
        log.i("Google", "Code-Quelle: ${best?.optString("kind") ?: "Kopier-Schaltfläche"}")

        onStatus(Str.s(R.string.g_read))
        var prep = JsResult.obj(webView.evalJs("__hx.prepare($chunkSizeChars)"))
            ?: throw ExtractionException(Str.s(R.string.g_prepare_failed))
        if (prep.optBoolean("pending")) {
            log.i("Google", "Quelltext wird über die Kopier-Schaltfläche der Seite erfasst (Zwischenablage bleibt unberührt)")
            for (i in 0 until 20) {
                delay(300)
                val p = JsResult.obj(webView.evalJs("__hx.prepared()"))
                if (p?.optBoolean("ready") == true) { prep = p; break }
            }
        } else {
            prep = JsResult.obj(webView.evalJs("__hx.prepared()")) ?: prep
        }
        if (!prep.optBoolean("ready")) throw ExtractionException(Str.s(R.string.g_not_ready, prep.optString("reason", "-")))

        val totalLen = prep.optInt("length")
        val chunks = prep.optInt("chunks")
        val source = prep.optString("source")
        log.i("Google", "Gesamtlänge: ${"%,d".format(totalLen)} Zeichen")
        log.i("Google", "Chunk-Größe: ${"%,d".format(chunkSizeChars)} Zeichen, Anzahl Chunks: $chunks, Quelle: $source")
        if (!prep.optBoolean("htmlLike")) throw ExtractionException(Str.s(R.string.g_not_html))
        if (totalLen <= 0 || chunks <= 0) throw ExtractionException(Str.s(R.string.g_empty))

        val transfer = withContext(Dispatchers.IO) { HtmlChunkTransfer(target, totalLen, chunks) }
        try {
            for (i in 0 until chunks) {
                onStatus(Str.s(R.string.g_block_n_of_m, i + 1, chunks))
                val raw = webView.evalJs("__hx.chunk($i)", timeoutMs = 30_000)
                val chunk = JsResult.string(raw) ?: throw ExtractionException(Str.s(R.string.g_chunk_failed, i + 1, chunks))
                withContext(Dispatchers.IO) { transfer.append(i, chunk) }
                log.d("Google", "Chunk ${i + 1}/$chunks (${chunk.length} Zeichen)")
                onProgress(i + 1, chunks, 0)
            }
        } catch (e: Exception) {
            transfer.close(); throw e
        }

        var jsHash: String? = null
        for (i in 0 until 40) {
            val h = JsResult.obj(webView.evalJs("__hx.hash()"))
            jsHash = h?.optString("hash")?.takeIf { it.isNotBlank() && it != "null" }
            if (jsHash != null || (h?.optString("error")?.let { it.isNotBlank() && it != "null" } == true)) break
            delay(250)
        }
        val result = withContext(Dispatchers.IO) { transfer.finish(jsHash) }
        webView.evalJs("window.__hx && __hx.release()")
        log.i("Google", "Rekonstruktion: ${result.charCount} Zeichen, ${result.byteCount} Bytes UTF-8, Länge ${if (result.lengthOk) "OK" else "FEHLER"}")
        log.i("Google", "SHA-256 nativ: ${result.sha256}")
        log.i("Google", "SHA-256 JS:    ${jsHash ?: "nicht verfügbar"} → ${when (result.hashOk) { true -> "SHA-256 OK"; false -> "SHA-256 ABWEICHUNG"; null -> "nicht geprüft" }}")
        if (!result.verified) throw ExtractionException(Str.s(R.string.g_integrity, "${result.charCount}/$totalLen", "${result.hashOk}"), integrity = true)
        return Extracted(result.file, result.charCount, result.byteCount, chunks, chunkSizeChars, result.sha256, jsHash, source, true)
    }
}
