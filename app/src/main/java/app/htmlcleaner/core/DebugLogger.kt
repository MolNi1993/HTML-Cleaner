package app.htmlcleaner.core

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * When the debug protocol is written:
 *  - during the first 24 hours after the first installation,
 *  - afterwards only during the first [restartMinutes] minutes after each app start (default 1),
 *  - always when „dauerhaft“ is switched on,
 *  - or after the manual instant activation (until the app is closed).
 */
class LogPolicy(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
    val processStart: Long = System.currentTimeMillis()
    val firstInstall: Long = runCatching {
        appContext.packageManager.getPackageInfo(appContext.packageName, 0).firstInstallTime
    }.getOrDefault(processStart)

    @Volatile var manual: Boolean = false
        private set
    @Volatile var permanent: Boolean = prefs.getBoolean(KEY_PERMANENT, false)
        private set
    @Volatile var restartMinutes: Int = prefs.getInt(KEY_MINUTES, DEFAULT_MINUTES).coerceIn(1, MAX_MINUTES)
        private set

    private val listeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()
    fun onChange(l: () -> Unit) { listeners += l }
    private fun changed() = listeners.forEach { runCatching { it() } }

    fun setManual(on: Boolean) { manual = on; changed() }
    fun setPermanent(on: Boolean) { permanent = on; prefs.edit().putBoolean(KEY_PERMANENT, on).apply(); changed() }
    fun setRestartMinutes(m: Int) { restartMinutes = m.coerceIn(1, MAX_MINUTES); prefs.edit().putInt(KEY_MINUTES, restartMinutes).apply(); changed() }

    enum class Reason { MANUAL, PERMANENT, FIRST_INSTALL, AFTER_START, INACTIVE }

    /** Immutable view of the policy (for the UI). */
    data class Snapshot(val manual: Boolean, val permanent: Boolean, val restartMinutes: Int, val firstInstall: Long, val processStart: Long) {
        val installWindowEnd: Long get() = firstInstall + 24 * 3_600_000L
        val restartWindowEnd: Long get() = processStart + restartMinutes * 60_000L

        fun reason(now: Long = System.currentTimeMillis()): Reason = when {
            manual -> Reason.MANUAL
            permanent -> Reason.PERMANENT
            now < installWindowEnd -> Reason.FIRST_INSTALL
            now < restartWindowEnd -> Reason.AFTER_START
            else -> Reason.INACTIVE
        }

        fun isActive(now: Long = System.currentTimeMillis()) = reason(now) != Reason.INACTIVE

        /** End of the current automatic window (null = no automatic end or inactive). */
        fun activeUntil(now: Long = System.currentTimeMillis()): Long? = when (reason(now)) {
            Reason.FIRST_INSTALL -> maxOf(installWindowEnd, restartWindowEnd)
            Reason.AFTER_START -> restartWindowEnd
            else -> null
        }
    }

    fun snapshot() = Snapshot(manual, permanent, restartMinutes, firstInstall, processStart)
    fun reason(now: Long = System.currentTimeMillis()) = snapshot().reason(now)
    fun isActive(now: Long = System.currentTimeMillis()) = snapshot().isActive(now)

    companion object {
        const val DEFAULT_MINUTES = 1
        const val MAX_MINUTES = 10_080 // one week
        private const val KEY_PERMANENT = "log_permanent"
        private const val KEY_MINUTES = "log_restart_minutes"
    }
}

/**
 * Writes one human-readable debug protocol (.txt) per usage session while the
 * [LogPolicy] allows it.
 *
 * A new protocol is started on every app start and on every new processing run.
 * The file is created lazily on the first entry, so nothing is written while
 * logging is inactive.
 *
 * Sensitive values (cookies, tokens, passwords) are never passed to the logger;
 * [redact] additionally scrubs anything that looks like one.
 */
class DebugLogger(context: Context) {

    private val appContext = context.applicationContext
    val policy = LogPolicy(appContext)
    private val logDir = File(appContext.filesDir, "logs").apply { mkdirs() }
    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "DebugLogger").apply { isDaemon = true } }
    private val timeFmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.GERMANY)
    private val fileFmt = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US)

    @Volatile
    var currentFile: File? = null
        private set

    @Volatile
    private var pendingHeader: String? = null

    /** Starts a fresh log file (created on the first write). */
    @Synchronized
    fun startNewLog(reason: String, originalUrl: String? = null) {
        var name = "HTMLCleaner_Log_${fileFmt.format(Date())}.txt"
        var f = File(logDir, name)
        var n = 2
        while (f.exists()) { name = "HTMLCleaner_Log_${fileFmt.format(Date())}_$n.txt"; f = File(logDir, name); n++ }
        currentFile = f
        pendingHeader = buildHeader(reason, originalUrl)
    }

    private fun buildHeader(reason: String, originalUrl: String?): String {
        val pm = appContext.packageManager
        val pi = runCatching { pm.getPackageInfo(appContext.packageName, 0) }.getOrNull()
        val sb = StringBuilder()
        sb.appendLine("==================================================")
        sb.appendLine("HTML Cleaner – Debug-Protokoll / debug log")
        sb.appendLine("==================================================")
        sb.appendLine("App-Version     : ${pi?.versionName} (${pi?.longVersionCode})")
        sb.appendLine("Paket           : ${appContext.packageName}")
        sb.appendLine("Android-Version : ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        sb.appendLine("Gerätemodell    : ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
        sb.appendLine("WebView         : ${webViewVersion()}")
        sb.appendLine("Startzeit       : ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.GERMANY).format(Date())}")
        sb.appendLine("Anlass          : $reason")
        sb.appendLine("Sprache (UI)    : ${AppLanguage.current(appContext)}")
        sb.appendLine("Protokollierung : ${policy.reason().name}")
        if (originalUrl != null) sb.appendLine("Original-URL    : ${redact(originalUrl)}")
        sb.appendLine("==================================================")
        return sb.toString()
    }

    private fun webViewVersion(): String = runCatching {
        val p = androidx.webkit.WebViewCompat.getCurrentWebViewPackage(appContext)
        "${p?.packageName} ${p?.versionName}"
    }.getOrDefault("unbekannt")

    fun i(tag: String, msg: String) = log("INFO", tag, msg, null)
    fun w(tag: String, msg: String, t: Throwable? = null) = log("WARN", tag, msg, t)
    fun e(tag: String, msg: String, t: Throwable? = null) = log("FEHLER", tag, msg, t)
    fun d(tag: String, msg: String) = log("DEBUG", tag, msg, null)

    private fun log(level: String, tag: String, msg: String, t: Throwable?) {
        if (!policy.isActive()) return
        val line = buildString {
            append(timeFmt.format(Date())).append(' ').append(level.padEnd(6)).append(' ')
            append('[').append(tag).append("] ").append(redact(msg))
            if (t != null) {
                append('\n')
                val sw = StringWriter(); t.printStackTrace(PrintWriter(sw)); append(sw.toString().trimEnd())
            }
        }
        android.util.Log.println(
            when (level) { "FEHLER" -> android.util.Log.ERROR; "WARN" -> android.util.Log.WARN; "DEBUG" -> android.util.Log.DEBUG; else -> android.util.Log.INFO },
            "HtmlCleaner/$tag", line
        )
        writer.execute {
            runCatching {
                val f = currentFile ?: synchronized(this) {
                    if (currentFile == null) startNewLog("App-Start")
                    currentFile!!
                }
                val header = pendingHeader
                if (header != null) {
                    pendingHeader = null
                    f.appendText(header + "\n", Charsets.UTF_8)
                }
                f.appendText(line + "\n", Charsets.UTF_8)
            }
        }
    }

    /** Blocks until everything queued so far is on disk. */
    fun flush() {
        runCatching { writer.submit {}.get() }
    }

    fun listLogs(): List<File> =
        (logDir.listFiles { f -> f.isFile && f.name.endsWith(".txt") } ?: emptyArray())
            .sortedByDescending { it.lastModified() }

    fun latestLog(): File? {
        flush()
        return currentFile?.takeIf { it.exists() } ?: listLogs().firstOrNull()
    }

    fun deleteAllLogs(keepCurrent: Boolean = true): Int {
        flush()
        var n = 0
        listLogs().forEach { f ->
            if (keepCurrent && f == currentFile) return@forEach
            if (f.delete()) n++
        }
        return n
    }

    companion object {
        private val SECRET_PATTERNS = listOf(
            Regex("(?i)(cookie|set-cookie|authorization|auth|token|access_token|id_token|session|sid|password|passwd|pwd)=([^&\\s;]+)"),
            Regex("(?i)(bearer)\\s+[A-Za-z0-9._\\-]+"),
        )

        fun redact(input: String): String {
            var s = input
            SECRET_PATTERNS.forEach { p -> s = p.replace(s) { m -> m.groupValues[1] + "=«entfernt»" } }
            return s
        }
    }
}
