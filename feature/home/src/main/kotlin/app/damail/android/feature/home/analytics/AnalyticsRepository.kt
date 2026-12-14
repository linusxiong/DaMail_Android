package app.damail.android.feature.home.analytics

import app.damail.android.core.data.AppGraph
import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.model.Analytics
import app.damail.android.core.network.api.InsightsApi
import app.damail.android.core.network.apiCall
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

/** Analytics per range, cache first: `analytics:<days>` holds the last response of each range. */
class AnalyticsRepository(
    private val api: InsightsApi,
    private val cache: JsonCache,
    private val io: CoroutineDispatcher = Dispatchers.Default,
) {
    fun observe(days: Int): Flow<Analytics?> = cache.observe(key(days), Analytics.serializer()).flowOn(io)

    suspend fun refresh(days: Int) {
        withContext(io) {
            val analytics = apiCall { api.analytics(days) }
            cache.put(key(days), analytics, Analytics.serializer())
        }
    }

    companion object {
        /** Ranges the server accepts. */
        val Ranges = listOf(7, 30, 90, 365)

        fun key(days: Int) = "analytics:$days"
    }
}

fun AppGraph.analyticsRepository(): AnalyticsRepository = singleton { AnalyticsRepository(it.network.service(), it.cache) }
