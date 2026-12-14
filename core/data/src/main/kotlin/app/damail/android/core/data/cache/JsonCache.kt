package app.damail.android.core.data.cache

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

/** Typed access to [CacheDao]. Corrupt or outdated entries read as null instead of crashing. */
class JsonCache(private val dao: CacheDao, private val json: Json, private val clock: () -> Long = System::currentTimeMillis) {
    suspend fun <T> get(key: String, serializer: KSerializer<T>): T? = dao.get(key)?.let { decode(it.json, serializer) }

    fun <T> observe(key: String, serializer: KSerializer<T>): Flow<T?> = dao
        .observe(key)
        .map { it?.json }
        .distinctUntilChanged()
        .map { raw -> raw?.let { decode(it, serializer) } }

    suspend fun <T> put(key: String, value: T, serializer: KSerializer<T>) =
        dao.put(CacheEntry(key, json.encodeToString(serializer, value), clock()))

    suspend fun delete(key: String) = dao.delete(key)

    suspend fun deletePrefix(prefix: String) = dao.deletePrefix(prefix)

    suspend fun clear() = dao.clear()

    /** Drops entries not refreshed for [maxAgeMillis]; called from app start. */
    suspend fun trim(maxAgeMillis: Long) = dao.deleteOlderThan(clock() - maxAgeMillis)

    private fun <T> decode(raw: String, serializer: KSerializer<T>): T? = runCatching { json.decodeFromString(serializer, raw) }.getOrNull()
}
