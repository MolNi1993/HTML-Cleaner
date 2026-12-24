package app.htmlcleaner.core

import app.htmlcleaner.R
import java.net.IDN
import java.net.URI

/**
 * Validates and normalises what the user typed or shared into the URL field.
 * Pure JVM logic – unit tested.
 */
object UrlInputManager {

    /** Localised message; plain German fallback where no Android resources exist (JVM tests). */
    private fun msg(id: Int, fallback: String, vararg a: Any?): String =
        if (Str.ready) Str.s(id, *a) else String.format(fallback, *a)


    sealed class Result {
        data class Valid(val url: String, val host: String) : Result()
        data class Invalid(val reason: String) : Result()
    }

    private val URL_IN_TEXT = Regex("""https?://[^\s<>"'«»]+""", RegexOption.IGNORE_CASE)

    /** Extracts the first http(s) URL from shared text such as "Titel – https://…". */
    fun extractFromSharedText(text: String): String? =
        URL_IN_TEXT.find(text)?.value?.trimEnd('.', ',', ')', ';', '!', '?', '"', '\'')

    fun normalize(input: String): Result {
        var s = input.trim().replace("\u200B", "")
        if (s.isEmpty()) return Result.Invalid(msg(R.string.url_empty, "Bitte eine URL eingeben."))
        extractFromSharedText(s)?.let { if (!s.startsWith("http", true) || s.contains(' ')) s = it }
        if (s.contains(' ')) return Result.Invalid(msg(R.string.url_spaces, "Die URL enthält Leerzeichen."))
        if (s.startsWith("//")) s = "https:$s"
        if (!Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").containsMatchIn(s)) s = "https://$s"

        val uri = try { URI(encodeUnsafe(s)) } catch (e: Exception) {
            return Result.Invalid(msg(R.string.url_invalid, "Ungültige URL: %1${'$'}s", e.message))
        }
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return Result.Invalid(msg(R.string.url_scheme, "Nur http- und https-Adressen werden unterstützt."))
        val rawHost = uri.host ?: uri.authority?.substringAfterLast('@')?.substringBefore(':')
        if (rawHost.isNullOrBlank()) return Result.Invalid(msg(R.string.url_no_host, "Die URL enthält keinen Hostnamen."))
        val asciiHost = try { IDN.toASCII(rawHost, IDN.ALLOW_UNASSIGNED).lowercase() } catch (e: Exception) {
            return Result.Invalid(msg(R.string.url_bad_host, "Ungültiger Hostname."))
        }
        if (!asciiHost.contains('.') && asciiHost != "localhost") return Result.Invalid(msg(R.string.url_host_incomplete, "Der Hostname „%1${'$'}s“ ist unvollständig.", rawHost))
        if (asciiHost.startsWith('.') || asciiHost.endsWith("..")) return Result.Invalid(msg(R.string.url_bad_host, "Ungültiger Hostname."))

        val port = if (uri.port != -1) ":${uri.port}" else ""
        val path = uri.rawPath.let { if (it.isNullOrEmpty()) "/" else it }
        val query = uri.rawQuery?.let { "?$it" } ?: ""
        val fragment = uri.rawFragment?.let { "#$it" } ?: ""
        return Result.Valid("$scheme://$asciiHost$port$path$query$fragment", asciiHost)
    }

    /** Percent-encodes what java.net.URI rejects but browsers accept: umlauts, spaces, |, ^, brackets in paths, a single % … */
    internal fun encodeUnsafe(s: String): String {
        val sb = StringBuilder()
        // only an address at the beginning counts, not one inside a path ("/web/2020/https://…")
        val schemeEnd = s.indexOf("://").let { if (it > 0 && s.substring(0, it).all { c -> c.isLetterOrDigit() || c in "+.-" }) it else -1 }
        val authEnd = if (schemeEnd >= 0) s.indexOfAny(charArrayOf('/', '?', '#'), schemeEnd + 3).let { if (it < 0) s.length else it } else 0
        sb.append(s, 0, authEnd)
        var inPath = true
        var i = authEnd
        while (i < s.length) {
            val cp = s.codePointAt(i)
            val ch = cp.toChar()
            if (cp == '?'.code || cp == '#'.code) inPath = false
            val ok = cp in 0x21..0x7E && when (ch) {
                '"', '<', '>', '\\', '^', '`', '{', '|', '}' -> false
                '[', ']' -> !inPath
                '%' -> i + 2 < s.length && isHex(s[i + 1]) && isHex(s[i + 2])
                else -> true
            }
            if (ok) sb.append(ch)
            else String(Character.toChars(cp)).toByteArray(Charsets.UTF_8).forEach { b -> sb.append('%').append("%02X".format(b.toInt() and 0xff)) }
            i += Character.charCount(cp)
        }
        return sb.toString()
    }

    private fun isHex(c: Char) = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'

    fun hostOf(url: String): String? = runCatching { URI(encodeUnsafe(url)).host?.lowercase() }.getOrNull()
}
