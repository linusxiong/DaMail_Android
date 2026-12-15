package app.damail.android.core.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import app.damail.android.core.data.cache.CacheDatabase
import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.data.live.LiveEvents
import app.damail.android.core.data.session.SessionRepository
import app.damail.android.core.data.session.SessionStore
import app.damail.android.core.data.settings.SettingsStore
import app.damail.android.core.network.AccessGate
import app.damail.android.core.network.DamailJson
import app.damail.android.core.network.DamailNetwork
import app.damail.android.core.network.SessionCookieJar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.util.concurrent.ConcurrentHashMap
import kotlin.reflect.KClass

/**
 * Manual dependency graph (ADR 0003). Created once in the Application; screens reach it through
 * `LocalAppGraph`. Feature repositories register themselves lazily with [singleton] instead of
 * being added here, so features never edit this file.
 */
class AppGraph(context: Context, val isDebug: Boolean, val versionName: String) {
    val context: Context = context.applicationContext
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val json = DamailJson

    val sessionStore = SessionStore(PreferenceDataStoreFactory.create { this.context.preferencesDataStoreFile("session") }, appScope)
    val settingsStore = SettingsStore(PreferenceDataStoreFactory.create { this.context.preferencesDataStoreFile("settings") })

    val session: SessionRepository by lazy { SessionRepository(sessionStore, { network }, { cache }, appScope) }

    val network: DamailNetwork by lazy {
        DamailNetwork(
            serverUrl = session,
            // Cookies (session and access gate) are stored and sent for the instance's host only.
            cookieJar = SessionCookieJar(sessionStore) { session.current()?.host },
            accessGate = AccessGate(sessionStore),
            locale = ::serverLocale,
            userAgent = "DaMail-Android/$versionName",
            debugLogging = isDebug,
        )
    }

    val database: CacheDatabase by lazy {
        Room
            .databaseBuilder(this.context, CacheDatabase::class.java, "cache.db")
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()
    }

    val cache: JsonCache by lazy { JsonCache(database.cacheDao(), json) }

    val liveEvents: LiveEvents by lazy { LiveEvents(network, session.state, appScope) }

    private val singletons = ConcurrentHashMap<KClass<*>, Any>()

    /** Returns the one instance of [type], creating it on first use. */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> singleton(type: KClass<T>, create: (AppGraph) -> T): T =
        singletons[type] as T? ?: synchronized(singletons) { singletons.getOrPut(type) { create(this) } as T }

    inline fun <reified T : Any> singleton(noinline create: (AppGraph) -> T): T = singleton(T::class, create)

    /** Locale sent to the server (`x-damail-locale`): the server supports zh-CN and en. */
    fun serverLocale(): String {
        val locale = context.resources.configuration.locales[0]
        return if (locale.language == "zh") "zh-CN" else "en"
    }
}
