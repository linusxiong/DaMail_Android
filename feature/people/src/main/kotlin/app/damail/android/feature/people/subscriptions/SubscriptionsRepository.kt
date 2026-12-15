package app.damail.android.feature.people.subscriptions

import app.damail.android.core.data.AppGraph
import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.model.SubscriptionFilter
import app.damail.android.core.model.SubscriptionPage
import app.damail.android.core.model.SubscriptionUnsubscribeResult
import app.damail.android.core.network.api.PeopleApi
import app.damail.android.core.network.apiCall
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

/**
 * Subscriptions of the last [DAYS] days, page numbered on the server. The first page of each filter is
 * cached as `subscriptions:<filter>`; later pages come from the network.
 */
class SubscriptionsRepository(
    private val api: PeopleApi,
    private val cache: JsonCache,
    private val io: CoroutineDispatcher = Dispatchers.Default,
) {
    /** Only the default order is cached: a list sorted another way must not show the default one while it loads. */
    fun observeFirstPage(filter: SubscriptionFilter): Flow<SubscriptionPage?> =
        cache.observe(key(filter), SubscriptionPage.serializer()).flowOn(io)

    /** [page] is 1-based. */
    suspend fun load(
        filter: SubscriptionFilter,
        page: Int,
        pageSize: Int = PAGE_SIZE,
        sort: SubscriptionSort = SubscriptionSort.Default,
    ): SubscriptionPage = withContext(io) {
        val result =
            apiCall {
                api.subscriptions(
                    days = DAYS,
                    page = page,
                    pageSize = pageSize,
                    filter = filter.wire,
                    sort = sort.field.wire,
                    order = if (sort.descending) "desc" else "asc",
                )
            }
        if (page == 1 && sort.isDefault) cache.put(key(filter), result, SubscriptionPage.serializer())
        result
    }

    suspend fun unsubscribe(messageId: Long): SubscriptionUnsubscribeResult = withContext(io) { apiCall { api.unsubscribe(messageId) } }

    companion object {
        const val DAYS = 90
        const val PAGE_SIZE = 50

        fun key(filter: SubscriptionFilter) = "subscriptions:${filter.wire}"
    }
}

fun AppGraph.subscriptionsRepository(): SubscriptionsRepository = singleton { SubscriptionsRepository(it.network.service(), it.cache) }
