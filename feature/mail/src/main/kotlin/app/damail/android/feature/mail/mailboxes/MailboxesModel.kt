package app.damail.android.feature.mail.mailboxes

import android.content.res.Resources
import androidx.compose.ui.graphics.Color
import app.damail.android.core.model.AccountStatus
import app.damail.android.core.model.AccountSummary
import app.damail.android.core.model.Folder
import app.damail.android.core.model.MailView
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.core.ui.navigation.Route
import app.damail.android.feature.mail.R
import app.damail.android.feature.mail.component.NavCount
import app.damail.android.feature.mail.component.NeedsReplyFilter
import app.damail.android.feature.mail.component.ServerColors
import app.damail.android.feature.mail.component.displayName
import app.damail.android.feature.mail.component.folderTitle
import app.damail.android.feature.mail.component.totalCount
import app.damail.android.feature.mail.component.unreadOrTotal
import app.damail.android.feature.mail.component.viewCount
import app.damail.android.feature.mail.component.viewTitleRes
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.data.isInbox
import app.damail.android.feature.mail.search.SearchLang
import app.damail.android.feature.mail.search.categoryQuery
import app.damail.android.feature.mail.search.labelQuery

/** Icons are resolved where `DamailIcons` can be read (its getters are composable). */
internal enum class MailboxIcon {
    AllInboxes,
    Inbox,
    Flag,
    Important,
    Reply,
    Waiting,
    Unread,
    Sent,
    Drafts,
    AllMail,
    Junk,
    Risky,
    Trash,
    Archive,
    Folder,

    /** A label or category: a dot in its color. */
    Dot,
}

/** The tick in front of a smart mailbox while the page is edited. */
internal enum class MailboxCheck {
    /** Not a smart mailbox: nothing to choose. */
    None,

    /** The inbox: always shown. */
    Fixed,
    Shown,
    Hidden,
}

/** One row of the page's list. All plain data: equal rows are skipped on recomposition. */
internal sealed interface MailboxEntry {
    val key: String
    val type: String

    /** Title of a card that folds away when tapped. */
    data class Section(
        override val key: String,
        val title: String,
        val expanded: Boolean,
        /** The mailbox failed to sync. */
        val failed: Boolean = false,
    ) : MailboxEntry {
        override val type = "section"
    }

    data class Row(
        override val key: String,
        val title: String,
        val icon: MailboxIcon,
        val route: Route,
        val count: NavCount?,
        /** Color of a [MailboxIcon.Dot]; null is the theme's primary. */
        val color: Color? = null,
        /** Depth of a folder inside other folders. */
        val indent: Int = 0,
        val check: MailboxCheck = MailboxCheck.None,
        val first: Boolean = false,
        val last: Boolean = false,
        /**
         * For the last shown row of a card and the hidden ones after it: how many hidden rows follow. While those fold
         * away the end of the card passes through these rows.
         */
        val hiddenBelow: Int? = null,
    ) : MailboxEntry {
        override val type = "row"
    }
}

internal const val LABELS_SECTION = "labels"
internal const val CATEGORIES_SECTION = "categories"

internal fun accountSection(id: Long) = "account:$id"

/** With a single mailbox its folders are the point of the page; several would push the rest off the screen. */
internal fun defaultExpanded(section: String, nav: MailNav): Boolean = !nav.multiAccount && section.startsWith("account:")

/**
 * Everything the page lists, top to bottom: the smart mailboxes, then a section per mailbox with its folders, the
 * labels shown in the sidebar, and the AI categories. Pure, so the mapping can be unit-tested.
 *
 * [hidden] holds the keys of smart mailboxes the user switched off (`AppSettings.hiddenMailboxes`); with [listHidden]
 * (edit mode) they are listed all the same. [expanded] holds the sections the user opened or closed; the others follow
 * [defaultExpanded].
 */
internal fun mailboxEntries(
    nav: MailNav,
    hidden: Set<String>,
    listHidden: Boolean,
    expanded: Map<String, Boolean>,
    lang: SearchLang,
    resources: Resources,
): List<MailboxEntry> = buildList {
    addCard(
        smartMailboxes(nav, resources)
            .filter { listHidden || it.check == MailboxCheck.Fixed || it.key !in hidden }
            .map { if (it.check != MailboxCheck.Fixed && it.key in hidden) it.copy(check = MailboxCheck.Hidden) else it },
    )

    fun section(key: String, title: String, failed: Boolean = false, rows: () -> List<MailboxEntry.Row>) {
        val open = expanded[key] ?: defaultExpanded(key, nav)
        add(MailboxEntry.Section(key, title, open, failed))
        if (open) addCard(rows())
    }
    for (account in nav.accounts) {
        section(accountSection(account.id), account.title(), failed = account.status == AccountStatus.Error) {
            accountRows(account, nav, resources)
        }
    }
    val labels = nav.labels.filter { it.pinned }
    if (labels.isNotEmpty()) {
        section(LABELS_SECTION, resources.getString(R.string.mail_section_labels)) {
            labels.map { label ->
                val name = label.displayName(lang)
                val stats = nav.stats?.labels?.get(label.id.toString())
                MailboxEntry.Row(
                    key = "label:${label.id}",
                    title = name,
                    icon = MailboxIcon.Dot,
                    color = ServerColors.parseOrNull(label.color),
                    route = Route.Mailbox(MailFilter(view = MailView.All, query = labelQuery(name))),
                    count = unreadOrTotal(stats?.unread ?: label.unread, stats?.total ?: label.total),
                )
            }
        }
    }
    // Important and spam have their own smart mailboxes; the web hides them here too.
    val categories = nav.categories.filter { it.key != "important" && it.key != "spam" }
    if (categories.isNotEmpty()) {
        section(CATEGORIES_SECTION, resources.getString(R.string.mail_section_categories)) {
            categories.map { category ->
                MailboxEntry.Row(
                    key = "category:${category.key}",
                    title = category.name.ifBlank { category.key },
                    icon = MailboxIcon.Dot,
                    color = ServerColors.parse(category.color),
                    route = Route.Mailbox(MailFilter(view = MailView.All, query = categoryQuery(category.key))),
                    count = nav.stats?.categories?.get(category.key)?.let { unreadOrTotal(it.unread, it.total) },
                )
            }
        }
    }
}

/** Adds [rows] as one card: only the outer ones are rounded. */
private fun MutableList<MailboxEntry>.addCard(rows: List<MailboxEntry.Row>) {
    val lastShown = rows.indexOfLast { it.check != MailboxCheck.Hidden }
    rows.forEachIndexed { i, row ->
        val inTail = i >= lastShown && lastShown < rows.lastIndex
        add(row.copy(first = i == 0, last = i == rows.lastIndex, hiddenBelow = if (inTail) rows.lastIndex - i else null))
    }
}

private fun AccountSummary.title(): String = name.ifBlank { email }

/** The inbox of one mailbox; the server reads an account without a view as its inbox. */
private fun AccountSummary.inboxRoute() = Route.Mailbox(MailFilter(view = null, accountId = id))

/**
 * The smart mailboxes in page order. Their keys are stored in the settings when hidden: do not rename them.
 * "All mail" and "Junk" only appear when a mailbox syncs such folders.
 */
private fun smartMailboxes(nav: MailNav, resources: Resources): List<MailboxEntry.Row> = buildList {
    fun row(key: String, titleRes: Int, icon: MailboxIcon, route: Route, count: NavCount?, check: MailboxCheck = MailboxCheck.Shown) =
        add(MailboxEntry.Row(key, resources.getString(titleRes), icon, route, count, check = check))

    fun view(view: MailView, icon: MailboxIcon) =
        row("view:${view.wire}", viewTitleRes(view), icon, Route.Mailbox(MailFilter(view = view)), viewCount(view, nav))

    row(
        key = "view:${MailView.Inbox.wire}",
        titleRes = if (nav.multiAccount) R.string.mail_all_inboxes else R.string.mail_view_inbox,
        icon = if (nav.multiAccount) MailboxIcon.AllInboxes else MailboxIcon.Inbox,
        route = Route.Mailbox(MailFilter()),
        count = viewCount(MailView.Inbox, nav),
        check = MailboxCheck.Fixed,
    )
    if (nav.multiAccount) {
        for (account in nav.accounts) {
            add(
                MailboxEntry.Row(
                    key = "inbox:${account.id}",
                    title = account.title(),
                    icon = MailboxIcon.Inbox,
                    route = account.inboxRoute(),
                    count = unreadOrTotal(account.inboxUnread, 0),
                    check = MailboxCheck.Shown,
                ),
            )
        }
    }
    view(MailView.Starred, MailboxIcon.Flag)
    view(MailView.Important, MailboxIcon.Important)
    row("view:needs-reply", R.string.mail_flag_is_needs_reply, MailboxIcon.Reply, Route.Mailbox(NeedsReplyFilter), null)
    view(MailView.Waiting, MailboxIcon.Waiting)
    view(MailView.Unread, MailboxIcon.Unread)
    view(MailView.Sent, MailboxIcon.Sent)
    row("outbox", R.string.mail_outbox, MailboxIcon.Drafts, Route.Outbox, totalCount(nav.stats?.draftsTotal))
    if (nav.hasExtraFolders) view(MailView.All, MailboxIcon.AllMail)
    if (nav.hasJunk) view(MailView.Junk, MailboxIcon.Junk)
    view(MailView.Risky, MailboxIcon.Risky)
}

/** The inbox and the synced folders of one mailbox. */
private fun accountRows(account: AccountSummary, nav: MailNav, resources: Resources): List<MailboxEntry.Row> = buildList {
    add(
        MailboxEntry.Row(
            key = "account-inbox:${account.id}",
            title = resources.getString(R.string.mail_folder_inbox),
            icon = MailboxIcon.Inbox,
            route = account.inboxRoute(),
            count = unreadOrTotal(account.inboxUnread, 0),
        ),
    )
    for ((folder, depth) in folderTree(nav.syncedFolders(account.id).filterNot { it.isInbox() })) {
        add(
            MailboxEntry.Row(
                key = "folder:${folder.id}",
                title = folderTitle(resources, folder),
                icon = folder.icon(),
                route = Route.Mailbox(MailFilter(view = null, folderId = folder.id)),
                count = unreadOrTotal(folder.unreadCount, folder.localCount, unreadless = folder.specialUse in UnreadlessFolders),
                indent = depth,
            ),
        )
    }
}

private val UnreadlessFolders = setOf("\\Sent", "\\Drafts", "\\Junk", "\\Trash")

/** The order of Apple's Mail; folders without a special use follow by name. */
private val SpecialOrder = listOf("\\Drafts", "\\Sent", "\\Junk", "\\Trash", "\\Archive", "\\All", "\\Flagged")

private val PageOrder: Comparator<Folder> =
    compareBy<Folder> { folder -> SpecialOrder.indexOf(folder.specialUse).let { if (it < 0) SpecialOrder.size else it } }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }

private fun Folder.icon(): MailboxIcon = when (specialUse) {
    "\\Drafts" -> MailboxIcon.Drafts
    "\\Sent" -> MailboxIcon.Sent
    "\\Junk" -> MailboxIcon.Junk
    "\\Trash" -> MailboxIcon.Trash
    "\\Archive" -> MailboxIcon.Archive
    "\\All" -> MailboxIcon.AllMail
    "\\Flagged" -> MailboxIcon.Flag
    else -> MailboxIcon.Folder
}

/**
 * [folders] in page order, each followed by the folders inside it, with the depth. The API gives paths but no
 * delimiter; it is the character in front of the folder's own name. A folder whose parent is not listed (not synced, or
 * a container such as `[Gmail]`) moves up to the nearest listed one, and special folders are always at the top level.
 */
internal fun folderTree(folders: List<Folder>): List<Pair<Folder, Int>> {
    val byPath = folders.associateBy { it.path }

    fun parentOf(folder: Folder): Folder? {
        if (folder.specialUse in SpecialOrder || !folder.path.endsWith(folder.name)) return null
        val head = folder.path.dropLast(folder.name.length)
        val delimiter = head.lastOrNull()?.takeUnless { it.isLetterOrDigit() } ?: return null
        var path = head.dropLast(1)
        while (path.isNotEmpty()) {
            byPath[path]?.let { return it }
            path = path.substringBeforeLast(delimiter, "")
        }
        return null
    }
    val children = folders.groupBy { parentOf(it)?.id }
    val result = mutableListOf<Pair<Folder, Int>>()

    fun add(parent: Long?, depth: Int) {
        for (folder in children[parent].orEmpty().sortedWith(PageOrder)) {
            result += folder to depth
            add(folder.id, depth + 1)
        }
    }
    add(null, 0)
    return result
}
