package app.htmlcleaner.core

import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI

/**
 * Resolves resource URLs against the effective base URL and finds every image
 * reference of the document (img/src, srcset, picture/source, lazy-loading
 * attributes, inline CSS background-image).
 *
 * Pure JVM logic – unit tested.
 */
object ResourceResolver {

    /** Attributes commonly used by lazy-loading libraries, in priority order. */
    val LAZY_SRC_ATTRS = listOf(
        "data-src", "data-lazy-src", "data-original", "data-lazy", "data-url",
        "data-hi-res-src", "data-full-src", "data-orig-src", "data-actualsrc", "data-echo",
        "data-img-src", "data-image", "data-lazyload", "data-src-large", "data-large-src",
    )
    val LAZY_SRCSET_ATTRS = listOf("data-srcset", "data-lazy-srcset", "data-original-srcset")

    data class SrcsetCandidate(val url: String, val width: Int?, val density: Double?)

    data class ImageRef(
        val url: String,              // absolute URL of the best candidate
        val alt: String,
        val origin: String,           // "img", "picture", "background", …
        val widthHint: Int?,
    )

    /**
     * Effective base: an existing <base href> (resolved against the original
     * URL, like browsers do) wins over the original page URL.
     */
    fun effectiveBaseUrl(originalUrl: String, baseHref: String?): String {
        if (baseHref.isNullOrBlank()) return originalUrl
        return resolve(originalUrl, baseHref) ?: originalUrl
    }

    fun resolve(base: String, ref: String?): String? {
        if (ref == null) return null
        val r = ref.trim().replace("\n", "").replace("\r", "").replace("\t", "")
        if (r.isEmpty() || r.startsWith("#")) return null
        val lower = r.lowercase()
        if (lower.startsWith("data:") || lower.startsWith("blob:")) return r
        if (lower.startsWith("javascript:") || lower.startsWith("about:") || lower.startsWith("mailto:") || lower.startsWith("tel:")) return null
        return try {
            val baseUri = URI(UrlInputManager.encodeUnsafe(base))
            val refUri = URI(UrlInputManager.encodeUnsafe(r))
            val resolved = baseUri.resolve(refUri)
            // java.net.URI keeps leading "/../" segments – browsers drop them.
            var s = resolved.toString()
            val schemeHost = Regex("^(https?://[^/]+)(/(?:\\.\\./)+)(.*)$").find(s)
            if (schemeHost != null) s = schemeHost.groupValues[1] + "/" + schemeHost.groupValues[3]
            s
        } catch (e: Exception) {
            null
        }
    }

    /** Parses a srcset attribute ("a.jpg 480w, b.jpg 1080w" / "a.jpg 1x, b.jpg 2x"). */
    fun parseSrcset(srcset: String?): List<SrcsetCandidate> {
        if (srcset.isNullOrBlank()) return emptyList()
        val out = ArrayList<SrcsetCandidate>()
        // Split on commas that are followed by whitespace or that separate descriptors;
        // URLs may themselves contain commas (e.g. image CDNs), so tokenise manually.
        var i = 0
        val s = srcset.trim()
        while (i < s.length) {
            while (i < s.length && (s[i].isWhitespace() || s[i] == ',')) i++
            if (i >= s.length) break
            val urlStart = i
            while (i < s.length && !s[i].isWhitespace()) i++
            var url = s.substring(urlStart, i)
            var descriptor = ""
            if (url.endsWith(",")) {
                url = url.trimEnd(',')
            } else {
                val dStart = i
                while (i < s.length && s[i] != ',') i++
                descriptor = s.substring(dStart, i).trim()
                if (i < s.length) i++ // skip comma
            }
            if (url.isEmpty()) continue
            var w: Int? = null
            var d: Double? = null
            descriptor.split(Regex("\\s+")).forEach { tok ->
                when {
                    tok.endsWith("w") -> w = tok.dropLast(1).toIntOrNull()
                    tok.endsWith("x") -> d = tok.dropLast(1).toDoubleOrNull()
                }
            }
            out.add(SrcsetCandidate(url, w, d))
        }
        return out
    }

    /** Highest-quality sensible candidate: largest width (≤ maxWidth if possible), else largest density. */
    fun bestFromSrcset(srcset: String?, maxWidth: Int = 2400): SrcsetCandidate? {
        val list = parseSrcset(srcset)
        if (list.isEmpty()) return null
        val withW = list.filter { it.width != null }
        if (withW.isNotEmpty()) {
            val inRange = withW.filter { it.width!! <= maxWidth }
            return (if (inRange.isNotEmpty()) inRange else withW).maxByOrNull { if (it.width!! <= maxWidth) it.width else -it.width }
        }
        return list.maxByOrNull { it.density ?: 1.0 }
    }

    private val PLACEHOLDER_SRC = Regex(
        "^(data:image/(gif|png|svg\\+xml)[;,].{0,400}|about:blank|.*/(blank|spacer|pixel|transparent|placeholder|lazy|loading)[^/]*\\.(gif|png|svg))$",
        RegexOption.IGNORE_CASE
    )

    fun isPlaceholder(src: String?): Boolean =
        src.isNullOrBlank() || PLACEHOLDER_SRC.matches(src.trim())

    /** The best URL for an <img> (not yet resolved). */
    fun bestImgSource(img: Element): String? {
        val parentPicture = img.parent()?.takeIf { it.normalName() == "picture" }
        val candidates = ArrayList<String>()
        // <picture><source srcset> candidates (first matching type we can decode)
        parentPicture?.children()?.filter { it.normalName() == "source" }?.forEach { src ->
            val type = src.attr("type").lowercase()
            if (type.isNotEmpty() && !(type.contains("jpeg") || type.contains("jpg") || type.contains("png") || type.contains("webp") || type.contains("gif"))) return@forEach
            val ss = src.attr("srcset").ifBlank { LAZY_SRCSET_ATTRS.map { src.attr(it) }.firstOrNull { it.isNotBlank() } ?: "" }
            bestFromSrcset(ss)?.let { candidates.add(it.url) }
        }
        val srcset = img.attr("srcset").ifBlank { LAZY_SRCSET_ATTRS.map { img.attr(it) }.firstOrNull { it.isNotBlank() } ?: "" }
        bestFromSrcset(srcset)?.let { candidates.add(0, it.url) }
        LAZY_SRC_ATTRS.forEach { a -> img.attr(a).takeIf { it.isNotBlank() && !isPlaceholder(it) }?.let { candidates.add(it) } }
        img.attr("src").takeIf { !isPlaceholder(it) }?.let { candidates.add(it) }
        return candidates.firstOrNull { it.isNotBlank() }
    }

    private val CSS_URL = Regex("""background(?:-image)?\s*:[^;]*?url\(\s*(['"]?)([^'")]+)\1\s*\)""", RegexOption.IGNORE_CASE)

    fun backgroundImageUrl(style: String?): String? =
        style?.let { CSS_URL.find(it)?.groupValues?.get(2)?.trim() }

    /** Collects all distinct image references in DOM order. */
    fun collectImages(doc: Document, baseUrl: String): List<ImageRef> {
        val seen = LinkedHashMap<String, ImageRef>()
        for (el in doc.getAllElements()) {
            when (el.normalName()) {
                "img" -> {
                    val best = bestImgSource(el) ?: continue
                    val abs = resolve(baseUrl, best) ?: continue
                    if (abs.startsWith("data:") && abs.length < 200) continue
                    seen.putIfAbsent(abs, ImageRef(abs, el.attr("alt"), if (el.parent()?.normalName() == "picture") "picture" else "img", el.attr("width").toIntOrNull()))
                }
                "image" -> { // SVG <image href>
                    val href = el.attr("href").ifBlank { el.attr("xlink:href") }
                    val abs = resolve(baseUrl, href) ?: continue
                    if (!abs.startsWith("data:")) seen.putIfAbsent(abs, ImageRef(abs, "", "svg-image", null))
                }
                else -> {
                    val bg = backgroundImageUrl(el.attr("style")) ?: el.attr("data-bg").ifBlank { el.attr("data-background-image") }.ifBlank { null }
                    if (bg != null) {
                        val abs = resolve(baseUrl, bg) ?: continue
                        if (!abs.startsWith("data:")) seen.putIfAbsent(abs, ImageRef(abs, "", "background", null))
                    }
                }
            }
        }
        return seen.values.toList()
    }
}
