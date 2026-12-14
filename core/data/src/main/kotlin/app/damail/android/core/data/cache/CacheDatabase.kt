package app.damail.android.core.data.cache

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * Read cache for server data (ADR 0004). Each entry is one server response stored as JSON under a
 * stable key, e.g. `threads:view=inbox` or `thread:<id>`. The server stays the source of truth;
 * the cache only makes cold starts instant and keeps already-seen mail readable offline.
 */
@Entity(tableName = "cache_entry")
data class CacheEntry(@PrimaryKey val key: String, val json: String, val updatedAt: Long)

@Dao
interface CacheDao {
    @Query("SELECT * FROM cache_entry WHERE `key` = :key")
    suspend fun get(key: String): CacheEntry?

    @Query("SELECT * FROM cache_entry WHERE `key` = :key")
    fun observe(key: String): Flow<CacheEntry?>

    @Upsert
    suspend fun put(entry: CacheEntry)

    @Query("DELETE FROM cache_entry WHERE `key` = :key")
    suspend fun delete(key: String)

    @Query("DELETE FROM cache_entry WHERE `key` LIKE :prefix || '%'")
    suspend fun deletePrefix(prefix: String)

    @Query("DELETE FROM cache_entry WHERE updatedAt < :before")
    suspend fun deleteOlderThan(before: Long)

    @Query("DELETE FROM cache_entry")
    suspend fun clear()
}

@Database(entities = [CacheEntry::class], version = 1, exportSchema = true)
abstract class CacheDatabase : RoomDatabase() {
    abstract fun cacheDao(): CacheDao
}
