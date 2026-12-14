package app.damail.android.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Analytics and reports (GET /api/v1/analytics, /api/v1/reports) mirrored from the web client
 * (web/src/api.ts). Numbers are counts of mail; dates are ISO instants unless noted.
 */

@Serializable
data class AnalyticsTotals(
    val received: Int = 0,
    val receivedPrev: Int = 0,
    val sent: Int = 0,
    val sentPrev: Int = 0,
    val senders: Int = 0,
    val analyzed: Int = 0,
    val needsReply: Int = 0,
    val replied: Int = 0,
)

/** One bucket of the trend: a day, or a week when [Analytics.bucket] is `week`. [date] is `YYYY-MM-DD`. */
@Serializable
data class AnalyticsPoint(val date: String, val received: Int = 0, val sent: Int = 0)

@Serializable
data class AnalyticsCategory(val category: String, val label: String = "", val count: Int = 0, val unread: Int = 0)

@Serializable
data class AnalyticsSender(val address: String, val name: String = "", val count: Int = 0, val unread: Int = 0, val last: String = "")

@Serializable
data class AnalyticsDomain(val domain: String, val count: Int = 0)

@Serializable
data class AnalyticsAccount(val accountId: Long, val name: String = "", val email: String = "", val received: Int = 0, val sent: Int = 0)

/** Unread inbox mail by age (independent of the selected range). */
@Serializable
data class AnalyticsBacklog(val d1: Int = 0, val d7: Int = 0, val d30: Int = 0, val older: Int = 0) {
    val total: Int get() = d1 + d7 + d30 + older
}

/** GET /api/v1/analytics?days=7|30|90|365 */
@Serializable
data class Analytics(
    val days: Int = 30,
    val start: String = "",
    val until: String = "",
    /** `day`, or `week` for the one-year range. */
    val bucket: String = "day",
    val totals: AnalyticsTotals = AnalyticsTotals(),
    val series: List<AnalyticsPoint> = emptyList(),
    /** `[weekday 0 = Sunday][hour 0..23]` */
    val heatmap: List<List<Int>> = emptyList(),
    val categories: List<AnalyticsCategory> = emptyList(),
    val senders: List<AnalyticsSender> = emptyList(),
    val domains: List<AnalyticsDomain> = emptyList(),
    val accounts: List<AnalyticsAccount> = emptyList(),
    val backlog: AnalyticsBacklog = AnalyticsBacklog(),
)

@Serializable
enum class ReportKind(val wire: String) {
    @SerialName("daily")
    Daily("daily"),

    @SerialName("weekly")
    Weekly("weekly"),
}

@Serializable
data class ReportItem(
    /** Message id. */
    val id: Long,
    val threadId: String,
    val subject: String = "",
    val from: String = "",
    val summary: String? = null,
    val date: String = "",
    val accountId: Long = 0,
)

/** A [ReportItem] with the bill's formatted amount (already localized by the server) and `YYYY-MM-DD` due date. */
@Serializable
data class ReportBill(
    val id: Long,
    val threadId: String,
    val subject: String = "",
    val from: String = "",
    val summary: String? = null,
    val date: String = "",
    val accountId: Long = 0,
    val amount: String? = null,
    val dueDate: String? = null,
)

@Serializable
data class ReportAccountStat(val accountId: Long, val name: String = "", val email: String = "", val received: Int = 0, val sent: Int = 0)

@Serializable
data class ReportCategory(val category: String, val label: String = "", val count: Int = 0)

@Serializable
data class ReportDay(val date: String, val received: Int = 0, val sent: Int = 0)

@Serializable
data class ReportSender(val name: String = "", val address: String = "", val count: Int = 0)

@Serializable
data class ReportDrafts(val sent: Int = 0, val failed: Int = 0, val pending: Int = 0)

@Serializable
data class ReportData(
    val until: String = "",
    val received: Int = 0,
    val receivedPrev: Int = 0,
    val sent: Int = 0,
    val unreadNow: Int = 0,
    val analyzed: Int = 0,
    val verificationCount: Int = 0,
    val byAccount: List<ReportAccountStat> = emptyList(),
    val byCategory: List<ReportCategory> = emptyList(),
    val byDay: List<ReportDay> = emptyList(),
    val topSenders: List<ReportSender> = emptyList(),
    val important: List<ReportItem> = emptyList(),
    val needsReply: List<ReportItem> = emptyList(),
    val bills: List<ReportBill> = emptyList(),
    val drafts: ReportDrafts = ReportDrafts(),
)

/** One row of GET /api/v1/reports */
@Serializable
data class ReportSummary(
    val id: Long,
    val kind: ReportKind = ReportKind.Daily,
    val title: String = "",
    val periodStart: String = "",
    val periodEnd: String = "",
    val createdAt: String = "",
    val received: Int = 0,
)

/** GET /api/v1/reports/:id, also the response of POST /api/admin/reports/generate */
@Serializable
data class Report(
    val id: Long,
    val kind: ReportKind = ReportKind.Daily,
    val title: String = "",
    val periodStart: String = "",
    val periodEnd: String = "",
    val createdAt: String = "",
    val data: ReportData = ReportData(),
    /** AI brief as plain text (lines may start with `-`). */
    val summary: String? = null,
    val summaryError: String? = null,
)

/** Body of POST /api/admin/reports/generate; [date] is any day (`YYYY-MM-DD`) inside the wanted period, null = last full period. */
@Serializable
data class GenerateReportBody(val kind: ReportKind, val date: String? = null)

/** Only the id of a draft: enough to count the replies waiting for approval (GET /api/v1/drafts?status=pending). */
@Serializable
data class PendingDraft(val id: Long)

/** What the overview keeps of the latest daily report. */
@Serializable
data class OverviewReport(val id: Long, val createdAt: String = "", val summary: String? = null, val bills: List<ReportBill> = emptyList())

/** Cached composite for the overview tab (cache key `overview`). The counters come from `stats`. */
@Serializable
data class OverviewData(
    /** First few threads that need a reply, and how many were found (up to the fetch limit). */
    val needsReply: List<ThreadSummary> = emptyList(),
    val needsReplyCount: Int = 0,
    val needsReplyMore: Boolean = false,
    val important: List<ThreadSummary> = emptyList(),
    val pendingApprovals: Int = 0,
    val dailyReport: OverviewReport? = null,
)
