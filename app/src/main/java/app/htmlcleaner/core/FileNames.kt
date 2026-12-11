package app.htmlcleaner.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Output file naming (spec §29). Pure JVM – unit tested. */
object FileNames {

    private val INVALID = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")
    private val WS = Regex("\\s+")
    private const val MAX_LEN = 150

    /**
     * Priority: rendered page title → <title> → og:title → domain + timestamp.
     */
    fun baseName(renderedTitle: String?, htmlTitle: String?, ogTitle: String?, url: String?, now: Date = Date()): String {
        for (candidate in listOf(renderedTitle, htmlTitle, ogTitle)) {
            val s = sanitize(candidate)
            if (s.isNotEmpty() && !looksLikeUrl(candidate!!)) return s
        }
        val host = url?.let { UrlInputManager.hostOf(it) }?.removePrefix("www.") ?: "webseite"
        val ts = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(now)
        return sanitize("${host}_$ts").ifEmpty { "webseite_$ts" }
    }

    private fun looksLikeUrl(s: String) = s.trim().startsWith("http://") || s.trim().startsWith("https://")

    fun sanitize(name: String?): String {
        if (name == null) return ""
        var s = name.replace('\u00A0', ' ')
        s = INVALID.replace(s, " ")
        s = WS.replace(s, " ").trim()
        s = s.trim('.', ' ')
        if (s.length > MAX_LEN) {
            s = s.substring(0, MAX_LEN)
            // do not end in the middle of a surrogate pair or with a separator
            if (s.isNotEmpty() && Character.isHighSurrogate(s.last())) s = s.dropLast(1)
            s = s.trimEnd(' ', '-', '–', ',', '.', ';')
        }
        val reserved = setOf("CON", "PRN", "AUX", "NUL", "COM1", "COM2", "COM3", "COM4", "LPT1", "LPT2", "LPT3")
        if (s.uppercase() in reserved) s = "_$s"
        return s
    }

    /** "Name.pdf", "Name (2).pdf", … – used when a file with the same name exists. */
    fun withCounter(base: String, ext: String, n: Int): String = if (n <= 1) "$base.$ext" else "$base ($n).$ext"
}
