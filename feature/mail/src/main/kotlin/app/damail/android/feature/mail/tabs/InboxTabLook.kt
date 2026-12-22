package app.damail.android.feature.mail.tabs

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import app.damail.android.core.data.settings.InboxTabColor
import app.damail.android.core.data.settings.InboxTabIcon
import app.damail.android.core.data.settings.InboxTabSpec
import app.damail.android.core.data.settings.TAB_PROMOTIONS
import app.damail.android.core.data.settings.TAB_TRANSACTIONS
import app.damail.android.core.data.settings.TAB_UPDATES
import app.damail.android.core.ui.theme.AppleColors
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.mail.R

/** The system yellow is too light for the white icon and name on it. */
private val TabYellow = Color(0xFFC79400)

/** How a tab over the inbox looks, in the row of tabs and on the pages that change it (ADR 0029). */
internal val InboxTabColor.color: Color
    get() =
        when (this) {
            InboxTabColor.Green -> AppleColors.Green
            InboxTabColor.Indigo -> AppleColors.Indigo
            InboxTabColor.Pink -> AppleColors.Pink
            InboxTabColor.Orange -> AppleColors.Orange
            InboxTabColor.Red -> AppleColors.Red
            InboxTabColor.Yellow -> TabYellow
            InboxTabColor.Purple -> AppleColors.Purple
            InboxTabColor.Teal -> AppleColors.Teal
            InboxTabColor.Blue -> AppleColors.Blue
            InboxTabColor.Gray -> AppleColors.Gray
        }

internal val InboxTabIcon.vector: ImageVector
    @Composable get() =
        when (this) {
            InboxTabIcon.Transactions -> DamailIcons.Transactions
            InboxTabIcon.Updates -> DamailIcons.Updates
            InboxTabIcon.Promotions -> DamailIcons.Promotions
            InboxTabIcon.Person -> DamailIcons.Person
            InboxTabIcon.Group -> DamailIcons.Group
            InboxTabIcon.Calendar -> DamailIcons.Calendar
            InboxTabIcon.Receipt -> DamailIcons.Receipt
            InboxTabIcon.Shipping -> DamailIcons.Shipping
            InboxTabIcon.Payments -> DamailIcons.Payments
            InboxTabIcon.Key -> DamailIcons.Key
            InboxTabIcon.Flag -> DamailIcons.Flag
            InboxTabIcon.Label -> DamailIcons.Label
            InboxTabIcon.Folder -> DamailIcons.Folder
            InboxTabIcon.Code -> DamailIcons.Code
            InboxTabIcon.Important -> DamailIcons.Important
        }

/** Its own name, or the translated one of a default tab that was not renamed. */
@Composable
internal fun InboxTabSpec.title(): String = name ?: when (id) {
    TAB_TRANSACTIONS -> stringResource(R.string.mail_tab_transactions)
    TAB_UPDATES -> stringResource(R.string.mail_tab_updates)
    TAB_PROMOTIONS -> stringResource(R.string.mail_tab_promotions)
    else -> ""
}
