package app.damail.android.feature.mail.tabs

import androidx.compose.ui.graphics.Color
import app.damail.android.core.data.settings.InboxTabColor
import app.damail.android.core.data.settings.InboxTabIcon
import app.damail.android.core.data.settings.InboxTabSpec
import app.damail.android.core.model.Label
import app.damail.android.core.ui.theme.AppleColors
import app.damail.android.feature.mail.R
import app.damail.android.feature.mail.component.ServerColors
import app.damail.android.feature.mail.component.displayName
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.search.SearchLang
import app.damail.android.core.ui.R as UiR

/** Categories and labels [tab] holds, by name and in the server's order. What was deleted on the web is left out. */
internal fun contentNames(tab: InboxTabSpec, nav: MailNav, lang: SearchLang): List<String> =
    nav.categories.filter { it.key in tab.categories }.map { nav.categoryName(it.key) } +
        nav.labels.filter { it.id in tab.labels }.map { it.displayName(lang) }

/** One line a tab can be composed of. [id]: a category's key or a label's id. */
internal data class Choice<T>(val id: T, val name: String, val color: Color)

/**
 * Every category of the server. "Spam" too: it is only the AI's opinion, the mail itself stays in the inbox (what lies in
 * the junk folder is not in the inbox whatever its category).
 */
internal fun categoryChoices(nav: MailNav): List<Choice<String>> =
    nav.categories.map { Choice(it.key, nav.categoryName(it.key), ServerColors.parse(it.color)) }

/** Every label, those of [first] in front: with many labels the ones that count here are not to be searched for. */
internal fun labelChoices(nav: MailNav, first: Set<Long>, lang: SearchLang): List<Choice<Long>> =
    nav.labels.sortedByDescending { it.id in first }.map { it: Label -> Choice(it.id, it.displayName(lang), ServerColors.parse(it.color)) }

/** For screen readers; the picture says it to everyone else. */
internal val InboxTabColor.nameRes: Int
    get() =
        when (this) {
            InboxTabColor.Green -> UiR.string.common_color_green
            InboxTabColor.Indigo -> UiR.string.common_color_indigo
            InboxTabColor.Pink -> UiR.string.common_color_pink
            InboxTabColor.Orange -> UiR.string.common_color_orange
            InboxTabColor.Red -> UiR.string.common_color_red
            InboxTabColor.Yellow -> R.string.mail_tabs_color_yellow
            InboxTabColor.Purple -> UiR.string.common_color_purple
            InboxTabColor.Teal -> UiR.string.common_color_teal
            InboxTabColor.Blue -> UiR.string.common_color_blue
            InboxTabColor.Gray -> R.string.mail_tabs_color_gray
        }

internal val InboxTabIcon.nameRes: Int
    get() =
        when (this) {
            InboxTabIcon.Transactions -> R.string.mail_tabs_icon_cart
            InboxTabIcon.Updates -> R.string.mail_tabs_icon_chat
            InboxTabIcon.Promotions -> R.string.mail_tabs_icon_megaphone
            InboxTabIcon.Person -> R.string.mail_tabs_icon_person
            InboxTabIcon.Group -> R.string.mail_tabs_icon_group
            InboxTabIcon.Calendar -> R.string.mail_tabs_icon_calendar
            InboxTabIcon.Receipt -> R.string.mail_tabs_icon_receipt
            InboxTabIcon.Shipping -> R.string.mail_tabs_icon_truck
            InboxTabIcon.Payments -> R.string.mail_tabs_icon_money
            InboxTabIcon.Key -> R.string.mail_tabs_icon_key
            InboxTabIcon.Flag -> R.string.mail_tabs_icon_flag
            InboxTabIcon.Label -> R.string.mail_tabs_icon_tag
            InboxTabIcon.Folder -> R.string.mail_tabs_icon_folder
            InboxTabIcon.Code -> R.string.mail_tabs_icon_code
            InboxTabIcon.Important -> R.string.mail_tabs_icon_exclamation
        }

/** "All Mail", as in the row of tabs. */
internal val AllMailTabColor = Color(0xFF6B7F99)
internal val PrimaryTabColor = AppleColors.Blue
