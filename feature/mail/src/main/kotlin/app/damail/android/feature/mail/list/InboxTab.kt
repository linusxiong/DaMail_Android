package app.damail.android.feature.mail.list

import app.damail.android.core.data.settings.InboxTabSpec
import app.damail.android.core.model.Label
import app.damail.android.core.model.MailView
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.data.TabRules
import app.damail.android.feature.mail.data.isInbox
import app.damail.android.feature.mail.search.categoryQuery
import app.damail.android.feature.mail.search.labelQuery

/** The ids of the two tabs that are always there. Those of the user's are the defaults' or random ones. */
const val TAB_PRIMARY = "primary"
const val TAB_ALL = "all"

/**
 * One tab over an inbox (ADR 0029), as the list sees it: what the server is asked and which rows of the answer belong here.
 * Compared by that content, so a tab the user changed is another list. How it looks is not part of it ([InboxTabs]).
 */
data class InboxTab(
    val id: String,
    /**
     * Search texts, any of them matches: one for all its categories (several `category:` words mean "or"), one for each
     * label (several `label:` words mean "and"). Null: the whole inbox. Empty: nothing at all, its labels are gone.
     */
    val searches: List<String>? = null,
    /** Who owns a row; null for "All Mail", which shows every one. */
    val rules: TabRules? = null,
    /** The server's answer also holds rows of other tabs, which are dropped here. */
    val mixed: Boolean = false,
) {
    /** What the tab claims; null for the two fixed ones. */
    val own: InboxTabSpec? get() = rules?.tabs?.firstOrNull { it.id == id }

    companion object {
        /** Everything; also what every list without tabs is. */
        val All = InboxTab(TAB_ALL)
    }
}

/**
 * "Primary", the tabs of [specs] and "All Mail". Only what the server can be asked for is claimed: a deleted label, or one
 * whose name its search syntax cannot express, leaves its mail where it would be without it.
 *
 * "Primary" cannot be asked for (the server cannot leave a category out, and mail that has not been analyzed yet must not go
 * missing): it reads the whole inbox and drops what the others claim.
 */
fun inboxTabs(specs: List<InboxTabSpec>, labels: List<Label>): List<InboxTab> {
    val labelSearches = labels.mapNotNull { label -> label.search()?.let { label.id to it } }.toMap()
    // Each category and label counts once, for the first tab that has it.
    val categories = HashSet<String>()
    val claimed = HashSet<Long>()
    val claims = specs.map { spec ->
        InboxTabSpec(
            id = spec.id,
            categories = spec.categories.sorted().filterTo(LinkedHashSet()) { categories.add(it) },
            labels = spec.labels.sorted().filterTo(LinkedHashSet()) { it in labelSearches && claimed.add(it) },
        )
    }
    val primary =
        InboxTab(
            TAB_PRIMARY,
            rules =
            TabRules(
                own = null,
                tabs = claims.filter { it.categories.isNotEmpty() || it.labels.isNotEmpty() },
                labelSearches = labelSearches.filterKeys { it in claimed },
            ),
            mixed = categories.isNotEmpty() || claimed.isNotEmpty(),
        )
    val custom =
        claims.map { own ->
            val searches = own.labels.associateWith { labelSearches.getValue(it) }
            InboxTab(
                own.id,
                searches = listOfNotNull(own.categories.ifEmpty { null }?.joinToString(" ", transform = ::categoryQuery)) + searches.values,
                // Of the others only the labels matter here: no search of this tab finds a row by their categories.
                rules =
                TabRules(
                    own.id,
                    claims.filter { it === own || it.labels.isNotEmpty() }.map { if (it === own) it else it.copy(categories = emptySet()) },
                    searches,
                ),
                mixed = claimed.isNotEmpty(),
            )
        }
    return listOf(primary) + custom + InboxTab.All
}

/** The search for a label under the first of its names that can be written; every one of them finds it. */
private fun Label.search(): String? = (listOf(name) + names.values).firstOrNull { it.isNotBlank() && it.isSearchable() }?.let(::labelQuery)

/** There is no way to escape a quote: a name with one must do without blanks, and must not look quoted. */
private fun String.isSearchable() = '"' !in this || (none { it.isWhitespace() } && !(startsWith('"') && indexOf('"', startIndex = 1) > 0))

/** What the row of tabs shows. [selected] and [unread] are ids. */
data class InboxTabs(
    /** The user's tabs, between "Primary" and "All Mail"; null for the moment until they have been read. */
    val specs: List<InboxTabSpec>?,
    val selected: String,
    val unread: Set<String> = emptySet(),
)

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
