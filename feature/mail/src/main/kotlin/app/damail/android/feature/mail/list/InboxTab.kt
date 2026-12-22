package app.damail.android.feature.mail.list

import app.damail.android.core.model.MailView
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.data.isInbox
import app.damail.android.feature.mail.search.categoryQuery

/**
 * The tabs over an inbox (ADR 0028). [categories]: the AI categories the server is asked for; several `category:` words
 * mean "any of them". [Primary] cannot be asked for: the server has no way to leave a category out, and mail that has
 * not been analyzed yet must not go missing. It reads the whole inbox and drops the other tabs' mail here ([without]).
 */
enum class InboxTab(val categories: Set<String> = emptySet()) {
    Primary,
    Transactions(setOf("finance", "shipping")),
    Updates(setOf("notification", "social")),
    Promotions(setOf("marketing")),
    All,
    ;

    /** Search syntax that narrows the inbox to this tab; null when the server is asked for the whole inbox. */
    val query: String? get() = categories.takeIf { it.isNotEmpty() }?.joinToString(" ") { categoryQuery(it) }

    /** Categories dropped from the server's pages. */
    val without: Set<String> get() = if (this == Primary) SortedOut else emptySet()

    private companion object {
        val SortedOut: Set<String> = entries.flatMapTo(HashSet()) { it.categories }
    }
}

/** What the tab row shows. */
data class InboxTabs(val selected: InboxTab, val unread: Set<InboxTab> = emptySet())

/** The unified inbox, one mailbox's inbox, or an inbox folder; never a search or another view. */
fun isInboxList(filter: MailFilter, nav: MailNav): Boolean = when {
    !filter.query.isNullOrBlank() -> false
    filter.folderId != null -> nav.folderById[filter.folderId]?.isInbox() == true
    filter.accountId != null -> filter.view == null || filter.view == MailView.Inbox
    else -> filter.view == MailView.Inbox
}

/** Whether the list can be split into tabs at all: an inbox on a server that has categorized something. */
fun hasInboxTabs(filter: MailFilter, nav: MailNav): Boolean =
    isInboxList(filter, nav) && nav.stats?.categories.orEmpty().values.any { it.total > 0 }
