package app.damail.android.feature.home.reports

import app.damail.android.core.data.AppGraph
import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.model.GenerateReportBody
import app.damail.android.core.model.Report
import app.damail.android.core.model.ReportKind
import app.damail.android.core.model.ReportSummary
import app.damail.android.core.network.api.InsightsApi
import app.damail.android.core.network.apiCall
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer

/**
 * Daily and weekly reports, cache first: `reports` is the list (newest period first), `report:<id>` one report.
 * Generating and deleting update both entries locally so the screens change without another round trip.
 */
class ReportsRepository(
    private val api: InsightsApi,
    private val cache: JsonCache,
    private val io: CoroutineDispatcher = Dispatchers.Default,
) {
    private val listSerializer = ListSerializer(ReportSummary.serializer())

    fun observeList(): Flow<List<ReportSummary>?> = cache.observe(KEY_LIST, listSerializer).flowOn(io)

    fun observeReport(id: Long): Flow<Report?> = cache.observe(reportKey(id), Report.serializer()).flowOn(io)

    suspend fun refreshList() {
        withContext(io) { cache.put(KEY_LIST, apiCall { api.reports(limit = LIST_LIMIT) }, listSerializer) }
    }

    suspend fun refreshReport(id: Long) {
        withContext(io) { cache.put(reportKey(id), apiCall { api.report(id) }, Report.serializer()) }
    }

    /**
     * Creates (or replaces) the report of a period. [date] is any `YYYY-MM-DD` inside it; null means the last
     * full period. Returns the report, already cached.
     */
    suspend fun generate(kind: ReportKind, date: String?): Report = withContext(io) {
        val report = apiCall { api.generateReport(GenerateReportBody(kind, date)) }
        cache.put(reportKey(report.id), report, Report.serializer())
        upsert(report.toSummary())
        report
    }

    suspend fun delete(id: Long) {
        withContext(io) {
            apiCall { api.deleteReport(id) }
            cache.delete(reportKey(id))
            val list = cache.get(KEY_LIST, listSerializer).orEmpty()
            cache.put(KEY_LIST, list.filter { it.id != id }, listSerializer)
        }
    }

    private suspend fun upsert(summary: ReportSummary) {
        val list = cache.get(KEY_LIST, listSerializer).orEmpty().filter { it.id != summary.id } + summary
        cache.put(KEY_LIST, list.sortedWith(NewestFirst), listSerializer)
    }

    companion object {
        const val KEY_LIST = "reports"
        const val LIST_LIMIT = 200

        fun reportKey(id: Long) = "report:$id"

        /** ISO instants of one format sort like time, so the strings can be compared. */
        val NewestFirst: Comparator<ReportSummary> = compareByDescending<ReportSummary> { it.periodStart }.thenByDescending { it.id }
    }
}

internal fun Report.toSummary() = ReportSummary(id, kind, title, periodStart, periodEnd, createdAt, data.received)

fun AppGraph.reportsRepository(): ReportsRepository = singleton { ReportsRepository(it.network.service(), it.cache) }
