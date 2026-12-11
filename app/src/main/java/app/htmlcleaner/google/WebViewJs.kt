package app.htmlcleaner.google

import android.webkit.WebView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume

/** evaluateJavascript as a suspend function (main thread, bounded wait). */
suspend fun WebView.evalJs(script: String, timeoutMs: Long = 15_000): String? = withContext(Dispatchers.Main) {
    withTimeoutOrNull(timeoutMs) {
        suspendCancellableCoroutine { cont ->
            try {
                evaluateJavascript(script) { r -> if (cont.isActive) cont.resume(r) }
            } catch (e: Throwable) {
                if (cont.isActive) cont.resume(null)
            }
        }
    }
}

object JsResult {
    /** Parses an evaluateJavascript result that is a JS object. */
    fun obj(raw: String?): JSONObject? {
        if (raw == null || raw == "null" || raw == "undefined") return null
        return runCatching {
            when (val v = JSONTokener(raw).nextValue()) {
                is JSONObject -> v
                is String -> JSONTokener(v).nextValue() as? JSONObject
                else -> null
            }
        }.getOrNull()
    }

    /** Decodes an evaluateJavascript result that is a JS string. */
    fun string(raw: String?): String? {
        if (raw == null || raw == "null" || raw == "undefined") return null
        return runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull()
    }

    fun quote(s: String): String = JSONObject.quote(s)

    fun arr(o: JSONObject?, key: String): JSONArray = o?.optJSONArray(key) ?: JSONArray()
}
