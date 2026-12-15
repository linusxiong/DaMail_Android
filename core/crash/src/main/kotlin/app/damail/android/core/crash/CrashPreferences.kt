package app.damail.android.core.crash

import android.content.Context

/** Whether new reports are sent. [Ask] is the default; nothing is ever sent without [Ask]'s yes or a remembered [Always]. */
enum class SendPolicy { Ask, Always, Never }

/** The little state crash reporting keeps besides the reports themselves. */
interface CrashPreferences {
    var policy: SendPolicy

    /** Time of the newest process exit already turned into a report (0: none yet). */
    var lastExitTimestamp: Long
}

/** Plain SharedPreferences: this module has no DataStore and reads these only off the main thread. */
class SharedPrefsCrashPreferences(context: Context) : CrashPreferences {
    private val prefs by lazy { context.applicationContext.getSharedPreferences("crash_reporting", Context.MODE_PRIVATE) }

    override var policy: SendPolicy
        get() = SendPolicy.entries.firstOrNull { it.name == prefs.getString(POLICY, null) } ?: SendPolicy.Ask
        set(value) = prefs.edit().putString(POLICY, value.name).apply()

    override var lastExitTimestamp: Long
        get() = prefs.getLong(LAST_EXIT, 0L)
        set(value) = prefs.edit().putLong(LAST_EXIT, value).apply()

    private companion object {
        const val POLICY = "policy"
        const val LAST_EXIT = "last_exit"
    }
}

/** Literal values the [Redactor] removes wherever they appear: the app sets the signed-in server's host here. */
object KnownValues {
    @Volatile
    var values: Set<String> = emptySet()
}
