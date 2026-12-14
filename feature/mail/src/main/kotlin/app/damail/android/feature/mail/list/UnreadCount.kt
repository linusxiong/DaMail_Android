package app.damail.android.feature.mail.list

import app.damail.android.core.model.MailView
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.search.categoryOfQuery
import app.damail.android.feature.mail.search.labelOfQuery

private val UnreadlessFolders = setOf("\\Sent", "\\Drafts", "\\Junk", "\\Trash")

/** Whether "mark everything read" makes sense for the list (not in own-mail, waiting, junk or trash lists). */
fun canMarkAllRead(filter: MailFilter, nav: MailNav): Boolean {
    val folder = filter.folderId?.let { nav.folderById[it] }
    if (folder != null) return folder.specialUse !in UnreadlessFolders
    if (filter.accountId != null) return true
    return filter.view !in setOf(MailView.Sent, MailView.Waiting, MailView.Junk)
}

/** Known number of unread messages in the list's scope (from the counters); null when the counters do not say. */
fun unreadCount(filter: MailFilter, nav: MailNav): Int? {
    val stats = nav.stats
    nav.folderById[filter.folderId]?.let { return it.unreadCount }
    nav.accountById[filter.accountId]?.let { return it.inboxUnread }
    categoryOfQuery(filter.query)?.let { return stats?.categories?.get(it)?.unread }
    labelOfQuery(filter.query)?.let { name ->
        val label =
            nav.labels.firstOrNull { l -> (listOf(l.name) + l.names.values).any { it.equals(name, ignoreCase = true) } } ?: return null
        return stats?.labels?.get(label.id.toString())?.unread ?: label.unread
    }
    if (!filter.query.isNullOrBlank()) return null
    return when (filter.view ?: MailView.Inbox) {
        MailView.Inbox -> if (nav.accounts.isNotEmpty()) nav.accounts.sumOf { it.inboxUnread } else stats?.inboxUnreadTotal
        MailView.Important -> stats?.importantUnread
        MailView.Unread -> stats?.unreadTotal
        MailView.Risky -> stats?.riskyUnread
        else -> null
    }
}
