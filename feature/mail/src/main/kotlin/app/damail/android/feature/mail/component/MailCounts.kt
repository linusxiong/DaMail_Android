package app.damail.android.feature.mail.component

import app.damail.android.core.model.MailStats
import app.damail.android.core.model.MailView
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.search.NEEDS_REPLY_QUERY

/** Inbox mail the AI judged to need an answer that the user has not given. */
internal val NeedsReplyFilter = MailFilter(view = MailView.Inbox, query = NEEDS_REPLY_QUERY)

internal enum class CountLevel { Total, Unread, Warning }

internal data class NavCount(val n: Int, val level: CountLevel)

/** Unread when there is any, else the total; folders that never hold unread mail show the total. */
internal fun unreadOrTotal(unread: Int, total: Int, unreadless: Boolean = false): NavCount? = when {
    !unreadless && unread > 0 -> NavCount(unread, CountLevel.Unread)
    total > 0 -> NavCount(total, CountLevel.Total)
    else -> null
}

internal fun totalCount(n: Int?, level: CountLevel = CountLevel.Total): NavCount? = n?.takeIf { it > 0 }?.let { NavCount(it, level) }

/** The number beside a view, from /api/v1/stats and the accounts list; null while unknown or zero. */
internal fun viewCount(view: MailView, nav: MailNav): NavCount? {
    val stats: MailStats = nav.stats ?: return null
    return when (view) {
        MailView.Inbox -> totalCount(
            if (nav.accounts.isNotEmpty()) nav.accounts.sumOf { it.inboxUnread } else stats.inboxUnreadTotal,
            CountLevel.Unread,
        )

        MailView.Important -> totalCount(stats.importantUnread, CountLevel.Unread)

        MailView.Waiting ->
            if (stats.followUpsDue > 0) totalCount(stats.followUpsDue, CountLevel.Unread) else totalCount(stats.waitingTotal)

        MailView.Unread -> totalCount(stats.unreadTotal)

        MailView.Starred -> totalCount(stats.starredTotal)

        MailView.Sent -> totalCount(stats.sentTotal)

        MailView.All -> totalCount(stats.allTotal)

        MailView.Junk -> totalCount(stats.junkTotal)

        MailView.Risky -> totalCount(stats.riskyTotal, if (stats.riskyUnread > 0) CountLevel.Warning else CountLevel.Total)
    }
}
