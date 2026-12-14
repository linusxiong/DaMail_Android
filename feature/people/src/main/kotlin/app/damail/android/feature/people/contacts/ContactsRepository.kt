package app.damail.android.feature.people.contacts

import app.damail.android.core.data.AppGraph
import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.model.AliasBody
import app.damail.android.core.model.AliasResult
import app.damail.android.core.model.ContactPage
import app.damail.android.core.model.IgnoreBody
import app.damail.android.core.model.IgnoreResult
import app.damail.android.core.model.IgnoredSender
import app.damail.android.core.model.UnignoreResult
import app.damail.android.core.network.api.PeopleApi
import app.damail.android.core.network.apiCall
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

enum class ContactSort(val wire: String) { Count("count"), Recent("recent") }

/** What the contacts list shows: free-text search, order, and whether only contacts that are not analyzed. */
data class ContactQuery(val text: String = "", val sort: ContactSort = ContactSort.Count, val ignoredOnly: Boolean = false) {
    /** The unfiltered first page is the one kept in the cache. */
    val isDefault: Boolean get() = text.isBlank() && sort == ContactSort.Count && !ignoredOnly
}

/**
 * Contacts, offset paged on the server. Only the first page of the unfiltered list is cached (`contacts`),
 * so the screen opens with something to show; searches and later pages always come from the network.
 */
class ContactsRepository(
    private val api: PeopleApi,
    private val cache: JsonCache,
    private val io: CoroutineDispatcher = Dispatchers.Default,
) {
    fun observeFirstPage(): Flow<ContactPage?> = cache.observe(KEY, ContactPage.serializer()).flowOn(io)

    suspend fun load(query: ContactQuery, offset: Int, limit: Int = PAGE_SIZE): ContactPage = withContext(io) {
        val page =
            apiCall {
                api.contacts(
                    query = query.text.trim().takeIf { it.isNotEmpty() },
                    sort = query.sort.wire,
                    ignored = if (query.ignoredOnly) 1 else null,
                    limit = limit,
                    offset = offset,
                )
            }
        if (query.isDefault && offset == 0) cache.put(KEY, page, ContactPage.serializer())
        page
    }

    suspend fun ignoredSenders(): List<IgnoredSender> = withContext(io) { apiCall { api.ignoredSenders() } }

    /** An empty [alias] removes the nickname. */
    suspend fun setAlias(address: String, alias: String): AliasResult =
        withContext(io) { apiCall { api.setAlias(address, AliasBody(alias.trim())) } }

    /** [pattern] is an address or `@domain`. Existing AI analyses of the sender are removed by the server. */
    suspend fun ignore(pattern: String): IgnoreResult = withContext(io) { apiCall { api.ignore(IgnoreBody(pattern)) } }

    suspend fun unignore(pattern: String): UnignoreResult = withContext(io) { apiCall { api.unignore(pattern) } }

    companion object {
        const val KEY = "contacts"
        const val PAGE_SIZE = 50
    }
}

/**
 * The ignore-list entry that covers [address]: the address itself, or the closest `@domain` above it
 * (a domain entry also covers its subdomains). Null when the address is not ignored.
 */
fun matchedIgnorePattern(address: String, patterns: Set<String>): String? {
    val a = address.lowercase()
    if (a in patterns) return a
    val labels = a.substringAfter('@', "").split('.')
    for (i in 0 until labels.size - 1) {
        val pattern = "@" + labels.drop(i).joinToString(".")
        if (pattern in patterns) return pattern
    }
    return null
}

fun AppGraph.contactsRepository(): ContactsRepository = singleton { ContactsRepository(it.network.service(), it.cache) }
