package app.damail.android.feature.mail.search

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.mail.R

@StringRes
internal fun flagRes(token: String): Int? = when (token) {
    "is:unread" -> R.string.mail_flag_is_unread
    "is:read" -> R.string.mail_flag_is_read
    "is:starred" -> R.string.mail_flag_is_starred
    "is:answered" -> R.string.mail_flag_is_answered
    "is:needs-reply" -> R.string.mail_flag_is_needs_reply
    "has:attachment" -> R.string.mail_flag_has_attachment
    "has:code" -> R.string.mail_flag_has_code
    "after:today" -> R.string.mail_flag_after_today
    "after:7d" -> R.string.mail_flag_after_7d
    "after:30d" -> R.string.mail_flag_after_30d
    "is:risky" -> R.string.mail_flag_is_risky
    "is:dangerous" -> R.string.mail_flag_is_dangerous
    "is:suspicious" -> R.string.mail_flag_is_suspicious
    else -> null
}

@StringRes
internal fun keyRes(key: String): Int? = when (key) {
    "from" -> R.string.mail_key_from
    "to" -> R.string.mail_key_to
    "subject" -> R.string.mail_key_subject
    "account" -> R.string.mail_key_account
    "folder" -> R.string.mail_key_folder
    "label" -> R.string.mail_key_label
    "category" -> R.string.mail_key_category
    "priority" -> R.string.mail_key_priority
    "after" -> R.string.mail_key_after
    "before" -> R.string.mail_key_before
    else -> null
}

@StringRes
private fun keyDescRes(key: String): Int? = when (key) {
    "from" -> R.string.mail_key_desc_from
    "to" -> R.string.mail_key_desc_to
    "subject" -> R.string.mail_key_desc_subject
    "account" -> R.string.mail_key_desc_account
    "folder" -> R.string.mail_key_desc_folder
    "label" -> R.string.mail_key_desc_label
    "category" -> R.string.mail_key_desc_category
    "priority" -> R.string.mail_key_desc_priority
    "after" -> R.string.mail_key_desc_after
    "before" -> R.string.mail_key_desc_before
    else -> null
}

@StringRes
private fun priorityRes(value: String): Int? = when (value) {
    "high" -> R.string.mail_priority_high
    "normal" -> R.string.mail_priority_normal
    "low" -> R.string.mail_priority_low
    else -> null
}

@StringRes
private fun specialFolderRes(value: String): Int? = when (value) {
    "inbox" -> R.string.mail_folder_inbox
    "sent" -> R.string.mail_folder_sent
    "drafts" -> R.string.mail_folder_drafts
    "trash" -> R.string.mail_folder_trash
    "junk" -> R.string.mail_folder_junk
    "archive" -> R.string.mail_folder_archive
    else -> null
}

/** The line icon in front of a suggestion. */
@Composable
internal fun Suggestion.icon(): ImageVector = when (kind) {
    SuggestionKind.Run -> if (canonical.isEmpty()) DamailIcons.Search else keyIcon(canonical)

    SuggestionKind.History -> DamailIcons.Schedule

    SuggestionKind.Quick -> flagIcon(canonical)

    SuggestionKind.Key -> if (canonical.endsWith(":")) keyIcon(canonical.removeSuffix(":")) else flagIcon(canonical)

    SuggestionKind.Value ->
        when (valueKey) {
            "folder" -> folderIcon(canonical)
            "is", "has" -> flagIcon(canonical)
            else -> keyIcon(valueKey.orEmpty())
        }
}

@Composable
private fun flagIcon(token: String): ImageVector = when (token) {
    "is:unread" -> DamailIcons.MarkUnread
    "is:read" -> DamailIcons.MarkRead
    "is:starred" -> DamailIcons.Flag
    "is:answered" -> DamailIcons.DoneAll
    "is:needs-reply" -> DamailIcons.Reply
    "has:attachment" -> DamailIcons.Attach
    "has:code" -> DamailIcons.Passcode
    "is:risky", "is:dangerous" -> DamailIcons.Warning
    "is:suspicious" -> DamailIcons.Shield
    else -> DamailIcons.Calendar
}

@Composable
private fun keyIcon(key: String): ImageVector = when (key) {
    "from" -> DamailIcons.Person
    "to" -> DamailIcons.Send
    "subject" -> DamailIcons.Report
    "account" -> DamailIcons.Mail
    "folder" -> DamailIcons.Folder
    "label" -> DamailIcons.Label
    "category" -> DamailIcons.Category
    "priority" -> DamailIcons.Important
    "after", "before" -> DamailIcons.Calendar
    else -> DamailIcons.Search
}

@Composable
private fun folderIcon(name: String): ImageVector = when (name) {
    "inbox" -> DamailIcons.Inbox
    "sent" -> DamailIcons.Send
    "drafts" -> DamailIcons.Draft
    "trash" -> DamailIcons.Delete
    "junk" -> DamailIcons.Junk
    "archive" -> DamailIcons.Archive
    else -> DamailIcons.Folder
}

private val RelativeDate = Regex("^(\\d{1,4})([dwmy])$")

/** "Last 7 days" for `7d`, "Today" for `today`; null for absolute dates. */
@Composable
private fun dateLabel(value: String, before: Boolean): String? {
    val text =
        when {
            value == "today" -> stringResource(R.string.mail_date_today)

            value == "yesterday" -> stringResource(R.string.mail_date_yesterday)

            else -> {
                val m = RelativeDate.find(value.lowercase()) ?: return null
                val n = m.groupValues[1].toInt()

                @PluralsRes val res =
                    when (m.groupValues[2]) {
                        "d" -> R.plurals.mail_date_days
                        "w" -> R.plurals.mail_date_weeks
                        "m" -> R.plurals.mail_date_months
                        else -> R.plurals.mail_date_years
                    }
                pluralStringResource(res, n, n)
            }
        }
    return if (before) stringResource(R.string.mail_date_before, text) else text
}

/** What the list shows for a suggestion. */
@Composable
internal fun Suggestion.titleText(lang: SearchLang): String {
    if (kind == SuggestionKind.Run) {
        val text = label.orEmpty()
        return keyRes(canonical)?.let { stringResource(R.string.mail_search_in_field, stringResource(it), text) } ?: text
    }
    label?.let { return it }
    return when (kind) {
        SuggestionKind.Run -> insert

        SuggestionKind.History -> localizeQuery(insert, lang)

        SuggestionKind.Quick -> flagRes(canonical)?.let { stringResource(it) } ?: canonical

        SuggestionKind.Key -> flagRes(canonical)?.let { stringResource(it) } ?: insert

        SuggestionKind.Value ->
            when (valueKey) {
                "priority" -> priorityRes(canonical)?.let { stringResource(it) }
                "folder" -> specialFolderRes(canonical)?.let { stringResource(it) }
                "is", "has" -> flagRes(canonical)?.let { stringResource(it) }
                "after", "before" -> dateLabel(canonical, before = valueKey == "before")
                else -> null
            } ?: canonical
    }
}

@Composable
internal fun Suggestion.descText(): String? {
    desc?.let { return it }
    if (kind == SuggestionKind.Key && canonical.endsWith(":")) return keyDescRes(canonical.removeSuffix(":"))?.let { stringResource(it) }
    return null
}
