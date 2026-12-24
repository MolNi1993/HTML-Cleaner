package app.htmlcleaner.core

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Entities
import org.jsoup.parser.Parser
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CharsetDecoder
import java.nio.charset.CodingErrorAction

/**
 * Prepares the complete HTML for local rendering while changing only what is
 * technically necessary. Nothing is removed – no article extraction, no
 * deletion of hidden/unknown blocks, no reader mode.
 *
 * Allowed normalisations (see spec §16):
 *  - fix encoding (BOM, charset detection, repair of UTF-8 mojibake)
 *  - add missing <html>/<head>/<body> (browser-compatible parse of malformed HTML)
 *  - resolve relative resource URLs against the effective base URL
 *  - make lazy-loaded images loadable without JavaScript (original attributes kept)
 */
class HtmlNormalizer(private val logger: ((String) -> Unit)? = null) {

    data class Options(
        val resolveRelativeUrls: Boolean = true,
        val fixLazyImages: Boolean = true,
        val addViewportIfMissing: Boolean = true,
    )

    data class PageMeta(
        val title: String?,
        val ogTitle: String?,
        val author: String?,
        val published: String?,
        val siteName: String?,
        val description: String?,
        val lang: String?,
        val baseUrl: String,
        val hadBaseElement: Boolean,
        val imageCount: Int,
    )

    data class Result(
        val processedFile: File,
        val meta: PageMeta,
        val detectedEncoding: String,
        val changes: List<String>,
        val inputChars: Int,
        val outputBytes: Long,
    )

    fun normalizeFile(rawFile: File, outFile: File, originalUrl: String, options: Options = Options()): Result {
        val (text, enc) = decodeBytes(rawFile.readBytes())
        return normalizeString(text, enc, outFile, originalUrl, options)
    }

    fun normalizeString(input: String, encoding: String, outFile: File, originalUrl: String, options: Options = Options()): Result {
        val changes = ArrayList<String>()
        var html = input
        if (html.isNotEmpty() && html[0] == '\uFEFF') { html = html.trimStart('\uFEFF'); changes.add("BOM entfernt") }
        repairMojibake(html)?.let { html = it; changes.add("UTF-8-Mojibake repariert") }

        val lowerHead = html.take(4096).lowercase()
        if (!lowerHead.contains("<html")) changes.add("<html> ergänzt")
        if (!html.contains("<head", ignoreCase = true)) changes.add("<head> ergänzt")
        if (!html.contains("<body", ignoreCase = true)) changes.add("<body> ergänzt")

        val doc: Document = Jsoup.parse(html, originalUrl, Parser.htmlParser())
        html = "" // allow GC of the big input copy

        val baseEl = doc.selectFirst("base[href]")
        val baseUrl = ResourceResolver.effectiveBaseUrl(originalUrl, baseEl?.attr("href"))

        normalizeCharsetMeta(doc, changes)
        if (options.addViewportIfMissing && doc.head().selectFirst("meta[name=viewport]") == null) {
            doc.head().prependElement("meta").attr("name", "viewport").attr("content", "width=device-width, initial-scale=1")
            changes.add("Viewport-Meta ergänzt")
        }
        if (options.fixLazyImages) fixLazyImages(doc, changes)
        if (options.resolveRelativeUrls) resolveUrls(doc, baseUrl, changes)

        val meta = extractMeta(doc, baseUrl, baseEl != null)

        doc.outputSettings()
            .prettyPrint(false)
            .charset(Charsets.UTF_8)
            .escapeMode(Entities.EscapeMode.base)
        // streamed to disk – no additional multi-megabyte String copy
        outFile.bufferedWriter(Charsets.UTF_8, 256 * 1024).use { w -> doc.html(w) }
        val outBytes = outFile.length()
        logger?.invoke("Normalisierung: ${changes.joinToString("; ").ifEmpty { "keine Änderungen notwendig" }}")
        return Result(outFile, meta, encoding, changes, input.length, outBytes)
    }

    private fun normalizeCharsetMeta(doc: Document, changes: MutableList<String>) {
        val head = doc.head()
        val metas = head.select("meta[charset], meta[http-equiv~=(?i)content-type]")
        var hadUtf8 = false
        metas.forEach { m ->
            if (m.hasAttr("charset")) {
                if (m.attr("charset").equals("utf-8", true)) hadUtf8 = true else { m.attr("charset", "utf-8"); changes.add("meta charset → utf-8") ; hadUtf8 = true }
            } else {
                m.attr("content", "text/html; charset=utf-8")
            }
        }
        if (!hadUtf8) {
            head.prependElement("meta").attr("charset", "utf-8")
            changes.add("meta charset=utf-8 ergänzt")
        }
    }

    private fun fixLazyImages(doc: Document, changes: MutableList<String>) {
        var fixed = 0
        var eager = 0
        doc.select("img, source, iframe").forEach { el: Element ->
            if (el.normalName() == "img" || el.normalName() == "iframe") {
                val src = el.attr("src")
                if (ResourceResolver.isPlaceholder(src)) {
                    val lazy = ResourceResolver.LAZY_SRC_ATTRS.map { el.attr(it) }.firstOrNull(ResourceResolver::isLazySource)
                    if (lazy != null) {
                        if (src.isNotBlank()) el.attr("data-hx-orig-src", src)
                        el.attr("src", lazy); fixed++
                    }
                }
                if (el.attr("loading").equals("lazy", true)) { el.attr("loading", "eager"); eager++ }
            }
            if (el.attr("srcset").isBlank()) {
                ResourceResolver.LAZY_SRCSET_ATTRS.map { el.attr(it) }.firstOrNull { it.isNotBlank() }?.let { el.attr("srcset", it); fixed++ }
            }
        }
        // Common lazy classes hide images via opacity until JS swaps them. We do not
        // delete anything; we only add a tiny style rule that makes such images visible.
        if (fixed > 0 || doc.select("img.lazyload, img.lazy, img[data-src]").isNotEmpty()) {
            doc.head().appendElement("style").attr("data-hx", "lazy")
                .appendText("img.lazyload,img.lazy,img[data-src],img[data-lazy-src]{opacity:1!important;visibility:visible!important}")
        }
        if (fixed > 0) changes.add("$fixed Lazy-Load-Bildquellen gesetzt")
        if (eager > 0) changes.add("$eager Bilder auf loading=eager gestellt")
    }

    private val URL_ATTRS = mapOf(
        "img" to listOf("src"), "source" to listOf("src"), "video" to listOf("src", "poster"), "audio" to listOf("src"),
        "link" to listOf("href"), "script" to listOf("src"), "a" to listOf("href"), "area" to listOf("href"),
        "iframe" to listOf("src"), "embed" to listOf("src"), "object" to listOf("data"), "input" to listOf("src"),
        "form" to listOf("action"), "track" to listOf("src"),
    )

    private fun resolveUrls(doc: Document, baseUrl: String, changes: MutableList<String>) {
        var n = 0
        doc.getAllElements().forEach { el ->
            URL_ATTRS[el.normalName()]?.forEach { a ->
                val v = el.attr(a)
                if (v.isNotBlank() && !v.startsWith("#") && !isAbsolute(v)) {
                    ResourceResolver.resolve(baseUrl, v)?.let { el.attr(a, it); n++ }
                }
            }
            for (a in listOf("srcset") + ResourceResolver.LAZY_SRCSET_ATTRS) {
                val v = el.attr(a)
                if (v.isNotBlank()) {
                    val rebuilt = ResourceResolver.parseSrcset(v).joinToString(", ") { c ->
                        val u = if (isAbsolute(c.url)) c.url else (ResourceResolver.resolve(baseUrl, c.url) ?: c.url)
                        u + (c.width?.let { " ${it}w" } ?: c.density?.let { " ${fmt(it)}x" } ?: "")
                    }
                    if (rebuilt != v) { el.attr(a, rebuilt); n++ }
                }
            }
            for (a in ResourceResolver.LAZY_SRC_ATTRS) {
                val v = el.attr(a)
                if (ResourceResolver.isLazySource(v) && !isAbsolute(v) && (v.contains('/') || v.contains('.'))) {
                    ResourceResolver.resolve(baseUrl, v)?.let { el.attr(a, it); n++ }
                }
            }
        }
        if (n > 0) changes.add("$n relative URLs aufgelöst")
    }

    private fun fmt(d: Double) = if (d == Math.floor(d)) d.toInt().toString() else d.toString()

    private fun isAbsolute(v: String): Boolean {
        val l = v.trim().lowercase()
        return l.startsWith("http://") || l.startsWith("https://") || l.startsWith("data:") || l.startsWith("blob:") ||
            l.startsWith("mailto:") || l.startsWith("tel:") || l.startsWith("javascript:") || l.startsWith("about:")
    }

    companion object {
        fun extractMeta(doc: Document, baseUrl: String, hadBase: Boolean): PageMeta {
            fun meta(vararg keys: String): String? {
                for (k in keys) {
                    val v = doc.selectFirst("meta[property=$k], meta[name=$k], meta[itemprop=$k]")?.attr("content")?.trim()
                    if (!v.isNullOrBlank()) return v
                }
                return null
            }
            // JSON-LD; the values are JSON strings and may contain escapes such as \u00e9 or \"
            val jsonLd = doc.select("script[type=application/ld+json]").map { it.data() }
            fun jsonValue(pattern: Regex): String? =
                jsonLd.firstNotNullOfOrNull { pattern.find(it)?.groupValues?.get(1) }?.let(::unescapeJson)
            return PageMeta(
                title = documentTitle(doc),
                ogTitle = meta("og:title", "twitter:title"),
                author = meta("author", "article:author", "parsely-author", "dc.creator", "byl")?.removePrefix("By ")?.removePrefix("Von ")
                    ?: jsonValue(JSON_AUTHOR),
                published = meta("article:published_time", "date", "publish-date", "pubdate", "dc.date", "datePublished", "parsely-pub-date")
                    ?: jsonValue(JSON_DATE) ?: doc.selectFirst("time[datetime]")?.attr("datetime"),
                siteName = meta("og:site_name", "application-name"),
                description = meta("description", "og:description"),
                lang = doc.selectFirst("html")?.attr("lang")?.ifBlank { null },
                baseUrl = baseUrl,
                hadBaseElement = hadBase,
                imageCount = ResourceResolver.collectImages(doc, baseUrl).size,
            )
        }

        private val JSON_AUTHOR = Regex(""""author"\s*:\s*(?:\[\s*)?\{[^}]*?"name"\s*:\s*"((?:[^"\\]|\\.){1,200})"""")
        private val JSON_DATE = Regex(""""datePublished"\s*:\s*"([^"]{4,60})"""")
        private val JSON_ESCAPE = Regex("""\\(?:u([0-9a-fA-F]{4})|(.))""")

        internal fun unescapeJson(s: String): String = JSON_ESCAPE.replace(s) { m ->
            val code = m.groupValues[1]
            if (code.isNotEmpty()) code.toInt(16).toChar().toString()
            else when (val c = m.groupValues[2]) { "n" -> "\n"; "r" -> "\r"; "t" -> "\t"; "b" -> "\b"; "f" -> "\u000C"; else -> c }
        }

        /** First title of the page. Malformed pages often have it outside <head>; titles of SVG graphics do not count. */
        private fun documentTitle(doc: Document): String? =
            doc.select("title").asSequence()
                .filter { el -> el.parents().none { it.normalName() == "svg" } }
                .map { TITLE_SPACE.replace(it.wholeText(), " ").trim() }
                .firstOrNull { it.isNotEmpty() }
        private val TITLE_SPACE = Regex("[ \\t\\n\\u000C\\r\\u00A0]+")

        /** Canonical / og:url of a saved page – used as base URL for local files without a known origin. */
        fun detectOriginalUrl(html: String): String? {
            val head = if (html.length > 300_000) html.substring(0, 300_000) else html
            val patterns = listOf(
                Regex("""<link[^>]+rel=["']?canonical["']?[^>]*href=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
                Regex("""<link[^>]+href=["']([^"']+)["'][^>]*rel=["']?canonical""", RegexOption.IGNORE_CASE),
                Regex("""<meta[^>]+property=["']og:url["'][^>]*content=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
                Regex("""<base[^>]+href=["'](https?://[^"']+)["']""", RegexOption.IGNORE_CASE),
                Regex("""<!-- saved from url=\(\d+\)(https?://\S+) -->""", RegexOption.IGNORE_CASE),
            )
            for (p in patterns) p.find(head)?.groupValues?.get(1)?.let { u -> if (u.startsWith("http")) return org.jsoup.parser.Parser.unescapeEntities(u, true) }
            return null
        }

        /**
         * Decodes a local file: BOM → <meta charset> → strict UTF-8 → windows-1252.
         */
        fun decodeBytes(bytes: ByteArray): Pair<String, String> {
            if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte())
                return String(bytes, 3, bytes.size - 3, Charsets.UTF_8) to "UTF-8 (BOM)"
            if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte())
                return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE) to "UTF-16LE (BOM)"
            if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte())
                return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE) to "UTF-16BE (BOM)"
            strictDecode(bytes, Charsets.UTF_8)?.let { return it to "UTF-8" }
            val head = String(bytes, 0, minOf(bytes.size, 4096), Charsets.ISO_8859_1)
            val declared = Regex("""charset\s*=\s*["']?([A-Za-z0-9_\-:.]+)""", RegexOption.IGNORE_CASE).find(head)?.groupValues?.get(1)
            if (declared != null) {
                runCatching { Charset.forName(declared) }.getOrNull()?.let { cs ->
                    return String(bytes, if (cs == Charsets.UTF_8) Charsets.UTF_8 else cs) to cs.name()
                }
            }
            return String(bytes, Charset.forName("windows-1252")) to "windows-1252 (Fallback)"
        }

        private fun strictDecode(bytes: ByteArray, cs: Charset): String? {
            val dec: CharsetDecoder = cs.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            return try { dec.decode(ByteBuffer.wrap(bytes)).toString() } catch (e: Exception) { null }
        }

        private val MOJIBAKE = Regex("Ã[¤¶¼„–œŸ©¨ ]|â€[žœ™“\u009d]|Ã\u009f")

        /**
         * If the text was UTF-8 decoded as Latin-1/cp1252 (typical "Ã¤" for "ä") and
         * contains no correctly encoded umlauts, reverse that double encoding.
         */
        fun repairMojibake(s: String): String? {
            val sample = if (s.length > 400_000) s.substring(0, 400_000) else s
            val bad = MOJIBAKE.findAll(sample).take(50).count()
            if (bad < 5) return null
            val good = sample.count { it in "äöüÄÖÜß„“" }
            if (good > bad) return null
            val cp1252 = Charset.forName("windows-1252")
            val enc = cp1252.newEncoder().onUnmappableCharacter(CodingErrorAction.REPORT).onMalformedInput(CodingErrorAction.REPORT)
            return try {
                val bytes = enc.encode(java.nio.CharBuffer.wrap(s))
                val arr = ByteArray(bytes.remaining()); bytes.get(arr)
                strictDecode(arr, Charsets.UTF_8)
            } catch (e: Exception) { null }
        }
    }
}
