package app.damail.android.feature.home.overview

import app.damail.android.core.data.AppGraph
import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.model.MailStats
import app.damail.android.core.model.OverviewData
import app.damail.android.core.model.OverviewReport
import app.damail.android.core.model.ReportKind
import app.damail.android.core.network.api.InsightsApi
import app.damail.android.core.network.api.MailApi
import app.damail.android.core.network.apiCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant

/** Search syntax of the web client for "mail waiting for my reply". */
internal const val NEEDS_REPLY_QUERY = "is:needs-reply -is:answered"

/**
 * Data of the overview tab, cache first (ADR 0004): the counters are the shared `stats` response, the
 * lists, the pending-approval count and the latest daily report are one `overview` entry.
 */
class OverviewRepository(
    private val mail: MailApi,
    private val insights: InsightsApi,
    private val cache: JsonCache,
    private val now: () -> Instant = Instant::now,
    private val io: CoroutineDispatcher = Dispatchers.Default,
) {
    val stats: Flow<MailStats?> = cache.observe(KEY_STATS, MailStats.serializer()).flowOn(io)

    val overview: Flow<OverviewData?> = cache.observe(KEY_OVERVIEW, OverviewData.serializer()).flowOn(io)

    /** Fetches counters and lists and writes them to the cache. Throws the first failure after writing what succeeded. */
    suspend fun refresh(): Unit = withContext(io) {
        val failures =
            coroutineScope {
                listOf(async { attempt { refreshStats() } }, async { attempt { refreshOverview() } }).map { it.await() }
            }
        failures.firstNotNullOfOrNull { it }?.let { throw it }
    }

    private suspend fun refreshStats() {
        cache.put(KEY_STATS, apiCall { mail.stats() }, MailStats.serializer())
    }

    private suspend fun refreshOverview() {
        val data =
            coroutineScope {
                val needsReply = async { apiCall { mail.threads(view = "inbox", query = NEEDS_REPLY_QUERY, limit = NEEDS_REPLY_FETCH) } }
                val important = async { apiCall { mail.threads(view = "important", query = "is:unread", limit = LIST_SIZE) } }
                val pending = async { optional { apiCall { insights.pendingDrafts() }.size } }
                val report = async { optional { latestDailyReport() } }
                val needs = needsReply.await()
                OverviewData(
                    needsReply = needs.items.take(LIST_SIZE),
                    needsReplyCount = needs.items.size,
                    needsReplyMore = needs.nextCursor != null,
                    important = important.await().items.take(LIST_SIZE),
                    pendingApprovals = pending.await() ?: 0,
                    dailyReport = report.await(),
                )
            }
        cache.put(KEY_OVERVIEW, data, OverviewData.serializer())
    }

    /** The newest daily report if it ended within the last two days; older ones are not "today". */
    private suspend fun latestDailyReport(): OverviewReport? {
        val latest = apiCall { insights.reports(kind = ReportKind.Daily.wire, limit = 1) }.firstOrNull() ?: return null
        val ended = runCatching { Instant.parse(latest.periodEnd) }.getOrNull() ?: return null
        if (ended.isBefore(now().minus(Duration.ofDays(2)))) return null
        val report = apiCall { insights.report(latest.id) }
        return OverviewReport(report.id, report.createdAt, report.summary, report.data.bills)
    }

    private suspend fun attempt(block: suspend () -> Unit): Throwable? = try {
        block()
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e
    }

    private suspend fun <T> optional(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    companion object {
        const val KEY_STATS = "stats"
        const val KEY_OVERVIEW = "overview"

        /** Rows shown per list on the overview. */
        const val LIST_SIZE = 5

        /** Needs-reply is fetched wider than it is shown, to give the counter a number. */
        const val NEEDS_REPLY_FETCH = 30
    }
}

fun AppGraph.overviewRepository(): OverviewRepository = singleton {
    OverviewRepository(it.network.service(), it.network.service(), it.cache)
}
