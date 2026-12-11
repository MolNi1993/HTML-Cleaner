package app.htmlcleaner.core

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.annotation.StringRes
import app.htmlcleaner.BuildConfig
import java.util.Locale

/**
 * In-app UI language (independent of the system language).
 *
 * The choice is stored in its own preferences file so that „Alles zurücksetzen“
 * in the settings does not change the language. Activities wrap their base
 * context with [wrap]; code outside the UI uses [Str].
 */
object AppLanguage {

    data class Language(val tag: String, val nativeName: String)

    /** Order as shown in the settings and on the first-start screen. */
    val ALL = listOf(
        Language("de", "Deutsch"),
        Language("en", "English"),
        Language("zh-CN", "中文（简体）"),
        Language("hi", "हिन्दी"),
        Language("es", "Español"),
        Language("fr", "Français"),
        Language("ar", "العربية"),
        Language("bn", "বাংলা"),
        Language("pt", "Português"),
        Language("ru", "Русский"),
        Language("ur", "اردو"),
    )

    private const val PREFS = "app_prefs"
    private const val KEY_LANGUAGE = "ui_language"
    private const val KEY_CHOSEN = "ui_language_chosen"

    @Volatile private var cached: Pair<String, Resources>? = null

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun current(ctx: Context): String {
        val t = prefs(ctx).getString(KEY_LANGUAGE, null) ?: BuildConfig.DEFAULT_LANGUAGE
        return if (ALL.any { it.tag == t }) t else BuildConfig.DEFAULT_LANGUAGE
    }

    fun currentLanguage(ctx: Context): Language = ALL.first { it.tag == current(ctx) }

    fun set(ctx: Context, tag: String) {
        prefs(ctx).edit().putString(KEY_LANGUAGE, tag).putBoolean(KEY_CHOSEN, true).commit()
        cached = null
    }

    /** First-start language screen (GitHub edition): shown until a language was confirmed once. */
    fun needsPicker(ctx: Context): Boolean = BuildConfig.SHOW_LANGUAGE_PICKER && !prefs(ctx).getBoolean(KEY_CHOSEN, false)

    fun locale(ctx: Context): Locale = Locale.forLanguageTag(current(ctx))

    fun wrap(base: Context): Context {
        val loc = locale(base)
        Locale.setDefault(loc)
        val cfg = Configuration(base.resources.configuration)
        cfg.setLocale(loc)
        cfg.setLayoutDirection(loc)
        return base.createConfigurationContext(cfg)
    }

    fun resources(ctx: Context): Resources {
        val tag = current(ctx)
        cached?.let { (t, r) -> if (t == tag) return r }
        val r = wrap(ctx.applicationContext).resources
        cached = tag to r
        return r
    }
}

/** Localised strings for code that has no Activity context (repository, export, service). */
object Str {
    @Volatile private var provider: (() -> Resources)? = null

    fun init(ctx: Context) {
        val app = ctx.applicationContext
        provider = { AppLanguage.resources(app) }
    }

    val ready: Boolean get() = provider != null

    fun s(@StringRes id: Int, vararg args: Any?): String =
        provider?.invoke()?.getString(id, *args) ?: "#$id"

    fun plural(id: Int, count: Int, vararg args: Any?): String =
        provider?.invoke()?.getQuantityString(id, count, *args) ?: "#$id"

    fun locale(): Locale = provider?.invoke()?.configuration?.locales?.get(0) ?: Locale.getDefault()
}
