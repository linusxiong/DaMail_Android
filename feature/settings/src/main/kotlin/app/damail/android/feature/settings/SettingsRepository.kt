package app.damail.android.feature.settings

import app.damail.android.core.data.AppGraph
import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.model.AccountSummary
import app.damail.android.core.model.MailView
import app.damail.android.core.model.ThreadSummary
import app.damail.android.core.model.UpdateStatus
import app.damail.android.core.network.api.AuthApi
import app.damail.android.core.network.api.LocaleBody
import app.damail.android.core.network.api.MailApi
import app.damail.android.core.network.api.SettingsApi
import app.damail.android.core.network.apiCall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer

/** What the mailbox status screen needs. */
interface MailboxSource {
    /** The cached account list (shared cache key `accounts`); emits again when another screen refreshes it. */
    fun cached(): Flow<List<AccountSummary>?>

    suspend fun load(): List<AccountSummary>

    suspend fun syncAccount(accountId: Long)

    suspend fun syncAll()
}

fun interface UpdateSource {
    suspend fun status(refresh: Boolean): UpdateStatus
}

fun interface ServerLocaleSetter {
    suspend fun set(locale: String)
}

class SettingsRepository(
    private val mail: MailApi,
    private val admin: SettingsApi,
    private val auth: AuthApi,
    private val cache: JsonCache,
) : MailboxSource,
    UpdateSource,
    ServerLocaleSetter {
    private val accountsSerializer = ListSerializer(AccountSummary.serializer())

    override fun cached(): Flow<List<AccountSummary>?> = cache.observe(ACCOUNTS_KEY, accountsSerializer).flowOn(Dispatchers.Default)

    override suspend fun load(): List<AccountSummary> {
        val accounts = apiCall { mail.accounts() }
        withContext(Dispatchers.Default) { cache.put(ACCOUNTS_KEY, accounts, accountsSerializer) }
        return accounts
    }

    override suspend fun syncAccount(accountId: Long) {
        apiCall { admin.syncAccount(accountId) }
    }

    override suspend fun syncAll() {
        apiCall { admin.syncAll() }
    }

    /** The newest inbox threads (one page): what the background check compares against its baseline. */
    suspend fun inbox(limit: Int = INBOX_PAGE): List<ThreadSummary> =
        apiCall { mail.threads(view = MailView.Inbox.wire, limit = limit) }.items

    override suspend fun status(refresh: Boolean): UpdateStatus = apiCall { admin.updates(if (refresh) 1 else null) }

    override suspend fun set(locale: String) {
        apiCall { auth.setLocale(LocaleBody(locale)) }
    }

    private companion object {
        const val ACCOUNTS_KEY = "accounts"
        const val INBOX_PAGE = 50
    }
}

fun AppGraph.settingsRepository(): SettingsRepository = singleton {
    SettingsRepository(network.service(), network.service(), network.service(), cache)
}
