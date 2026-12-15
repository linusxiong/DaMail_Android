package app.damail.android.feature.mail.component

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import app.damail.android.core.model.Folder
import app.damail.android.core.model.Label
import app.damail.android.core.model.MailView
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.feature.mail.R
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.search.SearchLang
import app.damail.android.feature.mail.search.categoryOfQuery
import app.damail.android.feature.mail.search.labelOfQuery
import app.damail.android.feature.mail.search.localizeQuery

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
        val label = nav.labels.firstOrNull { l -> (listOf(l.name) + l.names.values).any { it.equals(name, ignoreCase = true) } }
        return stringResource(R.string.mail_title_label, label?.displayName(lang) ?: name)
    }
    filter.query?.takeIf { it.isNotBlank() }?.let { return stringResource(R.string.mail_title_search, localizeQuery(it, lang)) }
    return stringResource(viewTitleRes(filter.view ?: MailView.Inbox))
}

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
    val select: String = res.getString(R.string.mail_select)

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
