package app.damail.android.feature.mail.component

import android.content.res.Resources
import androidx.compose.ui.graphics.Color
import app.damail.android.core.model.AccountStatus
import app.damail.android.core.model.Label
import app.damail.android.core.model.MailStats
import app.damail.android.core.model.MailView
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.feature.mail.R
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.data.isInbox
import app.damail.android.feature.mail.search.NEEDS_REPLY_QUERY
import app.damail.android.feature.mail.search.SearchLang
import app.damail.android.feature.mail.search.categoryQuery
import app.damail.android.feature.mail.search.labelQuery

/** Inbox mail the AI judged to need an answer that the user has not given. */
internal val NeedsReplyFilter = MailFilter(view = MailView.Inbox, query = NEEDS_REPLY_QUERY)

internal enum class CountLevel { Total, Unread, Warning }

internal data class NavCount(val n: Int, val level: CountLevel)

private val UnreadlessFolders = setOf("\\Sent", "\\Drafts", "\\Junk", "\\Trash")

/** The same ignoring the display title, so a pushed page with a custom title still highlights its entry. */
internal fun MailFilter.sameList(other: MailFilter) = copy(title = null) == other.copy(title = null)

/** Unread when there is any (bold in the drawer), else the total; folders that never hold unread mail show the total. */
internal fun unreadOrTotal(unread: Int, total: Int, unreadless: Boolean = false): NavCount? = when {
    !unreadless && unread > 0 -> NavCount(unread, CountLevel.Unread)
    total > 0 -> NavCount(total, CountLevel.Total)
    else -> null
}

private fun total(n: Int?, level: CountLevel = CountLevel.Total): NavCount? = n?.takeIf { it > 0 }?.let { NavCount(it, level) }

internal fun viewCount(view: MailView, nav: MailNav): NavCount? {
    val stats: MailStats = nav.stats ?: return null
    return when (view) {
        MailView.Inbox -> total(
            nav.accounts.sumOf {
                it.inboxUnread
            }.takeIf { nav.accounts.isNotEmpty() } ?: stats.inboxUnreadTotal,
            CountLevel.Unread,
        )

        MailView.Important -> total(stats.importantUnread, CountLevel.Unread)

        MailView.Waiting -> if (stats.followUpsDue > 0) total(stats.followUpsDue, CountLevel.Unread) else total(stats.waitingTotal)

        MailView.Unread -> total(stats.unreadTotal)

        MailView.Starred -> total(stats.starredTotal)

        MailView.Sent -> total(stats.sentTotal)

        MailView.All -> total(stats.allTotal)

        MailView.Junk -> total(stats.junkTotal)

        MailView.Risky -> total(stats.riskyTotal, if (stats.riskyUnread > 0) CountLevel.Warning else CountLevel.Total)
    }
}

/** Icons are resolved where `DamailIcons` can be read (its getters are composable). */
internal enum class DrawerIcon { Inbox, Star, Important, Reply, Waiting, Unread, Send, Mail, Junk, Risky, Folder }

internal sealed interface DrawerLeading {
    data class Symbol(val icon: DrawerIcon) : DrawerLeading

    /** [color] null: the theme's primary. [attention]: the mailbox failed to sync, drawn in the error color. */
    data class Dot(val color: Color?, val attention: Boolean = false) : DrawerLeading
}

/** One row of the drawer's list. All plain data: equal rows are skipped on recomposition. */
internal sealed interface DrawerEntry {
    val key: String
    val type: String

    data object Header : DrawerEntry {
        override val key = "header"
        override val type = "header"
    }

    /** A small muted title with a divider above it. */
    data class Section(val titleRes: Int) : DrawerEntry {
        override val key = "section:$titleRes"
        override val type = "section"
    }

    data class Item(
        override val key: String,
        val filter: MailFilter,
        val title: String,
        val leading: DrawerLeading,
        val count: NavCount?,
        val selected: Boolean,
        /** Folders under a mailbox. */
        val indented: Boolean = false,
        /** Set on a mailbox that has folders to show: the id the chevron toggles. */
        val expandAccountId: Long? = null,
        val expanded: Boolean = false,
    ) : DrawerEntry {
        override val type = "item"
    }
}

/** The views in drawer order; null stands for "needs reply" (an inbox search, no view of its own). */
internal fun drawerViews(nav: MailNav): List<MailView?> = buildList {
    add(MailView.Inbox)
    add(MailView.Starred)
    add(MailView.Important)
    add(null)
    add(MailView.Waiting)
    add(MailView.Unread)
    add(MailView.Sent)
    if (nav.hasExtraFolders) add(MailView.All)
    if (nav.hasJunk) add(MailView.Junk)
    add(MailView.Risky)
}

private fun MailView.icon(): DrawerIcon = when (this) {
    MailView.Inbox -> DrawerIcon.Inbox
    MailView.Important -> DrawerIcon.Important
    MailView.Waiting -> DrawerIcon.Waiting
    MailView.Unread -> DrawerIcon.Unread
    MailView.Starred -> DrawerIcon.Star
    MailView.Sent -> DrawerIcon.Send
    MailView.All -> DrawerIcon.Mail
    MailView.Junk -> DrawerIcon.Junk
    MailView.Risky -> DrawerIcon.Risky
}

/**
 * The list searches this label by one of its names. The drawer builds its own filter from the name in the interface
 * language, so a list opened under the other language (or from a link) is still this label's.
 */
private fun Label.isShownBy(current: MailFilter): Boolean {
    val q = current.query ?: return false
    if (current.view != MailView.All || current.accountId != null || current.folderId != null) return false
    return (listOf(name) + names.values).any { it.isNotBlank() && labelQuery(it).equals(q, ignoreCase = true) }
}

/** The mailbox the list is scoped to, directly or through one of its folders. */
internal fun scopedAccountId(current: MailFilter, nav: MailNav): Long? =
    current.accountId ?: current.folderId?.let { nav.folderById[it]?.accountId }

/**
 * Everything the drawer lists, top to bottom: header, the views, categories, pinned labels, then each
 * mailbox with its folders (the folders of the mailboxes in [expanded]). Counters come from /api/v1/stats and
 * the accounts and folders lists, with the same rules the old view picker used. Pure, so the mapping can be
 * unit-tested; `selected` marks the entry [current] shows.
 */
internal fun drawerEntries(
    nav: MailNav,
    current: MailFilter,
    lang: SearchLang,
    resources: Resources,
    expanded: Set<Long>,
): List<DrawerEntry> = buildList {
    add(DrawerEntry.Header)
    for (view in drawerViews(nav)) {
        val filter = if (view != null) MailFilter(view = view) else NeedsReplyFilter
        add(
            DrawerEntry.Item(
                key = if (view != null) "view:${view.wire}" else "view:needs-reply",
                filter = filter,
                title = resources.getString(if (view != null) viewTitleRes(view) else R.string.mail_flag_is_needs_reply),
                leading = DrawerLeading.Symbol(view?.icon() ?: DrawerIcon.Reply),
                count = view?.let { viewCount(it, nav) },
                selected = current.sameList(filter),
            ),
        )
    }
    // Important and spam have their own views / are not worth a list of their own; the web hides them too.
    val categories = nav.categories.filter { it.key != "important" && it.key != "spam" }
    if (categories.isNotEmpty()) {
        add(DrawerEntry.Section(R.string.mail_section_categories))
        for (category in categories) {
            val filter = MailFilter(view = MailView.All, query = categoryQuery(category.key))
            add(
                DrawerEntry.Item(
                    key = "category:${category.key}",
                    filter = filter,
                    title = category.name.ifBlank { category.key },
                    leading = DrawerLeading.Dot(ServerColors.parse(category.color)),
                    count = nav.stats?.categories?.get(category.key)?.let { unreadOrTotal(it.unread, it.total) },
                    selected = current.sameList(filter),
                ),
            )
        }
    }
    val labels = nav.labels.filter { it.pinned }
    if (labels.isNotEmpty()) {
        add(DrawerEntry.Section(R.string.mail_section_labels))
        for (label in labels) {
            val name = label.displayName(lang)
            val filter = MailFilter(view = MailView.All, query = labelQuery(name))
            val stats = nav.stats?.labels?.get(label.id.toString())
            add(
                DrawerEntry.Item(
                    key = "label:${label.id}",
                    filter = filter,
                    title = name,
                    leading = DrawerLeading.Dot(ServerColors.parseOrNull(label.color)),
                    count = unreadOrTotal(stats?.unread ?: label.unread, stats?.total ?: label.total),
                    selected = current.sameList(filter) || label.isShownBy(current),
                ),
            )
        }
    }
    if (nav.accounts.isNotEmpty()) {
        add(DrawerEntry.Section(R.string.mail_section_accounts))
        for (account in nav.accounts) {
            val inbox = MailFilter(view = null, accountId = account.id)
            val folders = nav.syncedFolders(account.id).filterNot { it.isInbox() }
            val open = account.id in expanded
            add(
                DrawerEntry.Item(
                    key = "account:${account.id}",
                    filter = inbox,
                    title = account.name.ifBlank { account.email },
                    leading = DrawerLeading.Dot(
                        ServerColors.forAccount(account.id, account.color),
                        attention = account.status == AccountStatus.Error,
                    ),
                    count = unreadOrTotal(account.inboxUnread, 0),
                    selected = current.sameList(inbox),
                    expandAccountId = account.id.takeIf { folders.isNotEmpty() },
                    expanded = open,
                ),
            )
            if (open) {
                for (folder in folders) {
                    val filter = MailFilter(view = null, folderId = folder.id)
                    add(
                        DrawerEntry.Item(
                            key = "folder:${folder.id}",
                            filter = filter,
                            title = folderTitle(resources, folder),
                            leading = DrawerLeading.Symbol(DrawerIcon.Folder),
                            count = unreadOrTotal(
                                folder.unreadCount,
                                folder.localCount,
                                unreadless = folder.specialUse in UnreadlessFolders,
                            ),
                            selected = current.sameList(filter),
                            indented = true,
                        ),
                    )
                }
            }
        }
    }
}
