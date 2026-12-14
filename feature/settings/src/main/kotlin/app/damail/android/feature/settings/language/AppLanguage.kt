package app.damail.android.feature.settings.language

import android.app.LocaleManager
import android.content.Context
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/** The app language choices. [System] follows the device. */
enum class AppLanguage(val tag: String) {
    System(""),
    ZhCn("zh-CN"),
    En("en"),
    ;

    /** The language the server should use for notifications, reports and AI answers (zh-CN or en). */
    fun serverLocale(systemLocale: Locale): String = when (this) {
        System -> serverLocaleFor(systemLocale)
        ZhCn -> "zh-CN"
        En -> "en"
    }

    companion object {
        /** Maps the platform's app-locale list (`"zh-CN,en"`, empty for "follow system") to a choice. */
        fun fromTags(tags: String?): AppLanguage {
            val first = tags?.substringBefore(',')?.trim().orEmpty()
            return when (first.substringBefore('-').lowercase(Locale.ROOT)) {
                "zh" -> ZhCn
                "en" -> En
                else -> System
            }
        }
    }
}

/** The server supports zh-CN and en only (`x-damail-locale`): anything Chinese is zh-CN, the rest en. */
fun serverLocaleFor(locale: Locale): String = if (locale.language == "zh") "zh-CN" else "en"

/** Reads and changes the app language through the platform. */
interface AppLanguageController {
    /** True when the platform has per-app languages (Android 13+); older versions follow the system. */
    val perApp: Boolean

    fun current(): AppLanguage

    fun apply(language: AppLanguage)

    /** The device language, ignoring any per-app override. */
    fun systemLocale(): Locale
}

class PlatformAppLanguageController(context: Context) : AppLanguageController {
    private val context = context.applicationContext

    override val perApp: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    override fun current(): AppLanguage = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        AppLanguage.fromTags(context.getSystemService(LocaleManager::class.java).applicationLocales.toLanguageTags())
    } else {
        AppLanguage.System
    }

    override fun apply(language: AppLanguage) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val locales = if (language == AppLanguage.System) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(language.tag)
        context.getSystemService(LocaleManager::class.java).applicationLocales = locales
    }

    override fun systemLocale(): Locale = Resources.getSystem().configuration.locales[0]
}
