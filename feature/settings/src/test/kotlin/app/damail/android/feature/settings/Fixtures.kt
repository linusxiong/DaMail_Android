package app.damail.android.feature.settings

import app.damail.android.core.data.cache.CacheDao
import app.damail.android.core.data.cache.CacheEntry
import app.damail.android.core.model.AccountStatus
import app.damail.android.core.model.AccountSummary
import app.damail.android.core.model.Sender
import app.damail.android.core.model.ThreadSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description

/** Synthetic inbox row; every value is made up. */
fun thread(
    id: String,
    latest: Long,
    unread: Boolean = true,
    lastDate: String = "2026-12-14T10:00:00Z",
    sender: String? = "Sender $id",
    address: String? = "$id@example.com",
    subject: String = "Subject $id",
    copies: List<String> = emptyList(),
) = ThreadSummary(
    threadId = id,
    latestMessageId = latest,
    subject = subject,
    from = Sender(sender, address),
    lastDate = lastDate,
    unread = unread,
    copyThreadIds = copies,
)

fun account(id: Long, status: AccountStatus = AccountStatus.Idle, error: String? = null, unread: Int = 0) = AccountSummary(
    id = id,
    name = "Account $id",
    email = "user$id@example.com",
    status = status,
    lastError = error,
    inboxUnread = unread,
)

/** Replaces Dispatchers.Main for ViewModel tests. */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(val dispatcher: TestDispatcher = StandardTestDispatcher()) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)

    override fun finished(description: Description) = Dispatchers.resetMain()
}

/** In-memory stand-in for the Room DAO behind [app.damail.android.core.data.cache.JsonCache]. */
class FakeCacheDao : CacheDao {
    private val entries = MutableStateFlow<Map<String, CacheEntry>>(emptyMap())

    override suspend fun get(key: String) = entries.value[key]

    override fun observe(key: String) = entries.map { it[key] }

    override suspend fun put(entry: CacheEntry) {
        entries.value = entries.value + (entry.key to entry)
    }

    override suspend fun delete(key: String) {
        entries.value = entries.value - key
    }

    override suspend fun deletePrefix(prefix: String) {
        entries.value = entries.value.filterKeys { !it.startsWith(prefix) }
    }

    override suspend fun deleteOlderThan(before: Long) {
        entries.value = entries.value.filterValues { it.updatedAt >= before }
    }

    override suspend fun clear() {
        entries.value = emptyMap()
    }
}
