package app.damail.android.feature.people

import app.damail.android.core.data.cache.CacheDao
import app.damail.android.core.data.cache.CacheEntry
import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.network.CookiePersistence
import app.damail.android.core.network.DamailJson
import app.damail.android.core.network.DamailNetwork
import app.damail.android.core.network.ServerUrlSource
import app.damail.android.core.network.SessionCookieJar
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Cookie
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/** In-memory stand-in for the Room table behind [JsonCache]. */
class FakeCacheDao : CacheDao {
    private val entries = MutableStateFlow<Map<String, CacheEntry>>(emptyMap())

    override suspend fun get(key: String): CacheEntry? = entries.value[key]

    override fun observe(key: String): Flow<CacheEntry?> = entries.map { it[key] }

    override suspend fun put(entry: CacheEntry) = entries.update { it + (entry.key to entry) }

    override suspend fun delete(key: String) = entries.update { it - key }

    override suspend fun deletePrefix(prefix: String) = entries.update { all -> all.filterKeys { !it.startsWith(prefix) } }

    override suspend fun deleteOlderThan(before: Long) = entries.update { all -> all.filterValues { it.updatedAt >= before } }

    override suspend fun clear() = entries.update { emptyMap() }

    fun keys(): Set<String> = entries.value.keys
}

/**
 * A DaMail instance for tests: the real network stack (URL rewriting, headers, error mapping) pointed at a
 * MockWebServer whose answers are registered per `METHOD /path`.
 */
class TestServer : AutoCloseable {
    private val server = MockWebServer()
    private val routes = ConcurrentHashMap<String, (RecordedRequest) -> MockResponse>()
    val requests = CopyOnWriteArrayList<RecordedRequest>()

    init {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    requests += request
                    val route = routes["${request.method} ${request.url.encodedPath}"]
                    return route?.invoke(request) ?: MockResponse.Builder().code(404).body("""{"error":"no route"}""").build()
                }
            }
        server.start()
    }

    val network =
        DamailNetwork(
            serverUrl = ServerUrlSource { server.url("/") },
            cookieJar =
            SessionCookieJar(
                object : CookiePersistence {
                    override fun load(): List<Cookie> = emptyList()

                    override fun save(cookies: List<Cookie>) = Unit
                },
            ),
            locale = { "en" },
            userAgent = "test",
        )

    val dao = FakeCacheDao()
    val cache = JsonCache(dao, DamailJson)

    inline fun <reified T : Any> api(): T = network.service()

    fun respond(method: String, path: String, body: String, code: Int = 200) {
        routes["$method $path"] = { json(body, code) }
    }

    /** Answers depend on the request (query parameters, body). */
    fun respondWith(method: String, path: String, answer: (RecordedRequest) -> String) {
        routes["$method $path"] = { json(answer(it), 200) }
    }

    private fun json(body: String, code: Int) =
        MockResponse.Builder().code(code).addHeader("content-type", "application/json").body(body).build()

    fun get(path: String, body: String, code: Int = 200) = respond("GET", path, body, code)

    fun requestsTo(method: String, path: String): List<RecordedRequest> = requests.filter {
        it.method == method &&
            it.url.encodedPath == path
    }

    override fun close() {
        server.close()
        network.client.dispatcher.executorService.shutdown()
        network.client.connectionPool.evictAll()
    }
}
