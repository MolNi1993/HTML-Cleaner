package app.htmlcleaner.core

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class PdfOrientation { PORTRAIT, LANDSCAPE, AUTO }
enum class SdocxMode { TEXT_AND_IMAGES, PAGE_IMAGES }

data class AppSettings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val javaScriptEnabled: Boolean = false,
    val blockTrackers: Boolean = true,
    val fixLazyImages: Boolean = true,
    val resolveRelativeUrls: Boolean = true,
    val keepHtmlAfterExport: Boolean = false,
    val googleLanguage: String = "auto",          // auto / de / en
    val chunkSizeKiB: Int = 256,
    val googleTimeoutSec: Int = 180,
    // export
    val exportTxt: Boolean = true,
    val exportPdf: Boolean = true,
    val exportSdocx: Boolean = false,
    val autoExportAfterProcessing: Boolean = false,
    val txtIncludeHeader: Boolean = true,
    val txtIncludeImageAlt: Boolean = false,
    val pdfOrientation: PdfOrientation = PdfOrientation.PORTRAIT,
    val pdfMarginMm: Int = 10,
    val pdfScalePercent: Int = 100,
    val pdfHeader: Boolean = false,
    val pdfShowUrl: Boolean = true,
    val pdfShowDate: Boolean = true,
    val sdocxMode: SdocxMode = SdocxMode.TEXT_AND_IMAGES,
    // folders (input and output are stored completely separately)
    val outputTreeUri: String? = null,
    val lastExplicitOutputTreeUri: String? = null,
    val inputTreeUri: String? = null,
    val urlExportHintShown: Boolean = false,
)

/**
 * SharedPreferences-backed settings. Input and output folders use separate
 * keys and separate setters – changing one never touches the other.
 */
class SettingsRepository(context: Context) {

    private val prefs: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppSettings> = _state.asStateFlow()
    val current: AppSettings get() = _state.value

    private fun load(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            theme = enumOr(prefs.getString("theme", null), d.theme),
            javaScriptEnabled = prefs.getBoolean("js", d.javaScriptEnabled),
            blockTrackers = prefs.getBoolean("blockTrackers", d.blockTrackers),
            fixLazyImages = prefs.getBoolean("fixLazy", d.fixLazyImages),
            resolveRelativeUrls = prefs.getBoolean("resolveUrls", d.resolveRelativeUrls),
            keepHtmlAfterExport = prefs.getBoolean("keepHtml", d.keepHtmlAfterExport),
            googleLanguage = prefs.getString("googleLang", d.googleLanguage) ?: d.googleLanguage,
            chunkSizeKiB = prefs.getInt("chunkKiB", d.chunkSizeKiB).coerceIn(128, 512),
            googleTimeoutSec = prefs.getInt("googleTimeout", d.googleTimeoutSec).coerceIn(60, 600),
            exportTxt = prefs.getBoolean("exTxt", d.exportTxt),
            exportPdf = prefs.getBoolean("exPdf", d.exportPdf),
            exportSdocx = prefs.getBoolean("exSdocx", d.exportSdocx),
            autoExportAfterProcessing = prefs.getBoolean("autoExport", d.autoExportAfterProcessing),
            txtIncludeHeader = prefs.getBoolean("txtHeader", d.txtIncludeHeader),
            txtIncludeImageAlt = prefs.getBoolean("txtAlt", d.txtIncludeImageAlt),
            pdfOrientation = enumOr(prefs.getString("pdfOrientation", null), d.pdfOrientation),
            pdfMarginMm = prefs.getInt("pdfMargin", d.pdfMarginMm).coerceIn(0, 40),
            pdfScalePercent = prefs.getInt("pdfScale", d.pdfScalePercent).coerceIn(30, 200),
            pdfHeader = prefs.getBoolean("pdfHeader", d.pdfHeader),
            pdfShowUrl = prefs.getBoolean("pdfUrl", d.pdfShowUrl),
            pdfShowDate = prefs.getBoolean("pdfDate", d.pdfShowDate),
            sdocxMode = enumOr(prefs.getString("sdocxMode", null), d.sdocxMode),
            outputTreeUri = prefs.getString("outputTree", null),
            lastExplicitOutputTreeUri = prefs.getString("lastOutputTree", null),
            inputTreeUri = prefs.getString("inputTree", null),
            urlExportHintShown = prefs.getBoolean("urlHintShown", false),
        )
    }

    private inline fun <reified E : Enum<E>> enumOr(v: String?, d: E): E =
        v?.let { runCatching { enumValueOf<E>(it) }.getOrNull() } ?: d

    fun update(transform: (AppSettings) -> AppSettings) {
        val old = _state.value
        val s = transform(old)
        val e = prefs.edit()
        e.putString("theme", s.theme.name)
        e.putBoolean("js", s.javaScriptEnabled)
        e.putBoolean("blockTrackers", s.blockTrackers)
        e.putBoolean("fixLazy", s.fixLazyImages)
        e.putBoolean("resolveUrls", s.resolveRelativeUrls)
        e.putBoolean("keepHtml", s.keepHtmlAfterExport)
        e.putString("googleLang", s.googleLanguage)
        e.putInt("chunkKiB", s.chunkSizeKiB)
        e.putInt("googleTimeout", s.googleTimeoutSec)
        e.putBoolean("exTxt", s.exportTxt)
        e.putBoolean("exPdf", s.exportPdf)
        e.putBoolean("exSdocx", s.exportSdocx)
        e.putBoolean("autoExport", s.autoExportAfterProcessing)
        e.putBoolean("txtHeader", s.txtIncludeHeader)
        e.putBoolean("txtAlt", s.txtIncludeImageAlt)
        e.putString("pdfOrientation", s.pdfOrientation.name)
        e.putInt("pdfMargin", s.pdfMarginMm)
        e.putInt("pdfScale", s.pdfScalePercent)
        e.putBoolean("pdfHeader", s.pdfHeader)
        e.putBoolean("pdfUrl", s.pdfShowUrl)
        e.putBoolean("pdfDate", s.pdfShowDate)
        e.putString("sdocxMode", s.sdocxMode.name)
        // folders: only written when they actually changed
        if (s.outputTreeUri != old.outputTreeUri) e.putString("outputTree", s.outputTreeUri)
        if (s.lastExplicitOutputTreeUri != old.lastExplicitOutputTreeUri) e.putString("lastOutputTree", s.lastExplicitOutputTreeUri)
        if (s.inputTreeUri != old.inputTreeUri) e.putString("inputTree", s.inputTreeUri)
        e.putBoolean("urlHintShown", s.urlExportHintShown)
        e.apply()
        _state.value = s
    }

    fun setOutputFolder(uri: String?) = update { it.copy(outputTreeUri = uri, lastExplicitOutputTreeUri = uri ?: it.lastExplicitOutputTreeUri) }
    fun setInputFolder(uri: String?) = update { it.copy(inputTreeUri = uri) }

    /** "Alles zurücksetzen": restores defaults (folders included). */
    fun resetAll() {
        prefs.edit().clear().apply()
        _state.value = AppSettings()
    }
}
