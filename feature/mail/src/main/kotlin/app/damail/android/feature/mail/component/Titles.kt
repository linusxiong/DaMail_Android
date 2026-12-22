package app.damail.android.feature.mail.component

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import app.damail.android.core.model.Folder
import app.damail.android.core.model.Label
import app.damail.android.core.model.MailView
import app.damail.android.core.model.ThreadSummary
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.feature.mail.R
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.search.SearchLang
import app.damail.android.feature.mail.search.categoryOfQuery
import app.damail.android.feature.mail.search.labelOfQuery
import app.damail.android.feature.mail.search.localizeQuery
import app.damail.android.core.ui.R as UiR

/** The UI language as the search syntax cares about it. */
@Composable
internal fun rememberSearchLang(): SearchLang = if (LocalConfiguration.current.locales[0].language == "zh") SearchLang.Zh else SearchLang.En

/** Label name in the UI language (the server sends one per language). */
internal fun Label.displayName(lang: SearchLang): String =
    names[if (lang == SearchLang.Zh) "zh-CN" else "en"]?.takeIf { it.isNotBlank() } ?: name

internal fun viewTitleRes(view: MailView): Int = when (view) {
    MailView.Inbox -> R.string.mail_view_inbox
    MailView.Important -> R.string.mail_view_important
    MailView.Unread -> R.string.mail_view_unread
    MailView.Starred -> R.string.mail_view_starred
    MailView.Waiting -> R.string.mail_view_waiting
    MailView.Risky -> R.string.mail_view_risky
    MailView.Sent -> R.string.mail_view_sent
    MailView.Junk -> R.string.mail_view_junk
    MailView.All -> R.string.mail_view_all
}

private fun folderRes(specialUse: String?): Int? = when (specialUse) {
    "\\Inbox" -> R.string.mail_folder_inbox
    "\\Sent" -> R.string.mail_folder_sent
    "\\Drafts" -> R.string.mail_folder_drafts
    "\\Trash" -> R.string.mail_folder_trash
    "\\Junk" -> R.string.mail_folder_junk
    "\\Archive" -> R.string.mail_folder_archive
    "\\All" -> R.string.mail_folder_all
    "\\Flagged" -> R.string.mail_folder_flagged
    else -> null
}

/** System folders get the UI language's name, custom folders keep theirs. */
@Composable
internal fun folderName(folder: Folder): String = folderTitle(LocalResources.current, folder)

internal fun folderTitle(resources: Resources, folder: Folder): String {
    val res = if (folder.path.equals("INBOX", ignoreCase = true)) R.string.mail_folder_inbox else folderRes(folder.specialUse)
    return if (res != null) resources.getString(res) else folder.name
}

private fun MailFilter.sameAs(other: MailFilter) = copy(title = null) == other

/** Title of the list a [filter] shows: mailbox/folder name, category, label, search or the view name. */
@Composable
internal fun filterTitle(filter: MailFilter, nav: MailNav): String {
    filter.title?.takeIf { it.isNotBlank() }?.let { return it }
    val lang = rememberSearchLang()
    if (filter.sameAs(NeedsReplyFilter)) return stringResource(R.string.mail_flag_is_needs_reply)
    val folder = filter.folderId?.let { nav.folderById[it] }
    if (folder != null) {
        val account = nav.accountById[folder.accountId]?.name
        val name = folderName(folder)
        return if (account != null) "$account · $name" else name
    }
    if (filter.accountId != null) return nav.accountById[filter.accountId]?.name ?: stringResource(R.string.mail_section_accounts)
    categoryOfQuery(filter.query)?.let { return stringResource(R.string.mail_title_category, nav.categoryName(it)) }
    labelOfQuery(filter.query)?.let { name ->
        return stringResource(R.string.mail_title_label, nav.labelNamed(name)?.displayName(lang) ?: name)
    }
    filter.query?.takeIf { it.isNotBlank() }?.let { return stringResource(R.string.mail_title_search, localizeQuery(it, lang)) }
    return stringResource(viewTitleRes(filter.view ?: MailView.Inbox))
}

/**
 * Title of a list page, as in Mail: what the list holds without naming the mailbox, which goes into the subtitle
 * ([listMailbox]). [filterTitle] says both in one line, for places that have no second one.
 */
@Composable
internal fun listTitle(filter: MailFilter, nav: MailNav): String {
    filter.title?.takeIf { it.isNotBlank() }?.let { return it }
    nav.folderById[filter.folderId]?.let { return folderName(it) }
    if (filter.accountId != null && filter.query.isNullOrBlank()) return stringResource(viewTitleRes(filter.view ?: MailView.Inbox))
    categoryOfQuery(filter.query)?.let { return nav.categoryName(it) }
    labelOfQuery(filter.query)?.let { name -> return nav.labelNamed(name)?.displayName(rememberSearchLang()) ?: name }
    return filterTitle(filter, nav)
}

/** The mailbox a list is limited to, when there are several to tell apart. */
internal fun listMailbox(filter: MailFilter, nav: MailNav): String? {
    val id = filter.accountId ?: nav.folderById[filter.folderId]?.accountId ?: return null
    return nav.accountById[id]?.let { it.name.ifBlank { it.email } }
}

private fun MailNav.labelNamed(name: String): Label? =
    labels.firstOrNull { l -> (listOf(l.name) + l.names.values).any { it.equals(name, ignoreCase = true) } }

/** Counters in a narrow column: 12000 → 1.2万 / 12k. */
internal fun shortCount(n: Int, lang: SearchLang): String = when {
    n < 10_000 -> n.toString()
    lang == SearchLang.Zh -> "${n / 1000 / 10.0}万".replace(".0万", "万")
    else -> "${n / 100 / 10.0}k".replace(".0k", "k")
}

/** Text the rows need, resolved once per list instead of once per row (docs/spec/performance.md). */
internal class RowTexts(private val res: Resources, val lang: SearchLang) {
    val noSubject: String = res.getString(R.string.mail_no_subject)
    val unknownSender: String = res.getString(R.string.mail_unknown_sender)
    val participantSep: String = res.getString(R.string.mail_participant_sep)
    val tagImportant: String = res.getString(R.string.mail_tag_important)
    val tagNeedsReply: String = res.getString(R.string.mail_tag_needs_reply)
    val riskDangerous: String = res.getString(R.string.mail_risk_dangerous)
    val riskSuspicious: String = res.getString(R.string.mail_risk_suspicious)
    val reminderDue: String = res.getString(R.string.mail_waiting_due)
    val them: String = res.getString(R.string.mail_waiting_them)
    val more: String = res.getString(UiR.string.common_more)
    val read: String = res.getString(R.string.mail_flag_is_read)
    val unread: String = res.getString(R.string.mail_flag_is_unread)
    val flag: String = res.getString(R.string.mail_swipe_flag)
    val unflag: String = res.getString(R.string.mail_swipe_unflag)
    val flagged: String = res.getString(R.string.mail_view_starred)
    val archive: String = res.getString(R.string.mail_action_archive)
    val delete: String = res.getString(R.string.mail_action_trash)
    val attachment: String = res.getString(R.string.mail_flag_has_attachment)
    val yesterday: String = res.getString(R.string.mail_date_yesterday)

    /** Who a conversation is with: everybody in it, or its sender. */
    fun sender(thread: ThreadSummary): String = if (thread.participants.isNotEmpty()) {
        thread.participants.joinToString(participantSep)
    } else {
        thread.from.name?.takeIf { it.isNotBlank() } ?: thread.from.address ?: unknownSender
    }

    /** "3 hours" below a day, "2 days" from then on. */
    fun waited(hours: Double): String = if (hours < 24) {
        val n = maxOf(1, Math.round(hours).toInt())
        res.getQuantityString(R.plurals.mail_hours, n, n)
    } else {
        val n = Math.round(hours / 24).toInt()
        res.getQuantityString(R.plurals.mail_days, n, n)
    }

    fun waitingFor(who: String, waited: String): String = res.getString(R.string.mail_waiting_for, who, waited)

    fun usually(time: String): String = res.getString(R.string.mail_waiting_usually, time)
}

@Composable
internal fun rememberRowTexts(): RowTexts {
    val resources = LocalResources.current
    val lang = rememberSearchLang()
    return androidx.compose.runtime.remember(resources, lang) { RowTexts(resources, lang) }
}
