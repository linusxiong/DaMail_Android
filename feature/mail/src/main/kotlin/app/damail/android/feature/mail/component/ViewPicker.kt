package app.damail.android.feature.mail.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.AccountStatus
import app.damail.android.core.model.MailStats
import app.damail.android.core.model.MailView
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.mail.R
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.data.isInbox
import app.damail.android.feature.mail.search.NEEDS_REPLY_QUERY
import app.damail.android.feature.mail.search.SearchLang
import app.damail.android.feature.mail.search.categoryQuery
import app.damail.android.feature.mail.search.labelQuery
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardColors
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Inbox mail the AI judged to need an answer that the user has not given. */
internal val NeedsReplyFilter = MailFilter(view = MailView.Inbox, query = NEEDS_REPLY_QUERY)

private enum class CountLevel { Total, Unread, Warning }

private class NavCount(val n: Int, val level: CountLevel)

private val UnreadlessFolders = setOf("\\Sent", "\\Drafts", "\\Junk", "\\Trash")

/** The same ignoring the display title, so a pushed page with a custom title still highlights its entry. */
private fun MailFilter.sameList(other: MailFilter) = copy(title = null) == other.copy(title = null)

private fun unreadOrTotal(unread: Int, total: Int, unreadless: Boolean = false): NavCount? = when {
    !unreadless && unread > 0 -> NavCount(unread, CountLevel.Unread)
    total > 0 -> NavCount(total, CountLevel.Total)
    else -> null
}

private fun total(n: Int?, level: CountLevel = CountLevel.Total): NavCount? = n?.takeIf { it > 0 }?.let { NavCount(it, level) }

private fun viewCount(view: MailView, nav: MailNav): NavCount? {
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

private fun viewIcon(view: MailView, icons: PickerIcons): ImageVector = when (view) {
    MailView.Inbox -> icons.inbox
    MailView.Important -> icons.important
    MailView.Waiting -> icons.waiting
    MailView.Unread -> icons.unread
    MailView.Starred -> icons.star
    MailView.Sent -> icons.send
    MailView.All -> icons.mail
    MailView.Junk -> icons.junk
    MailView.Risky -> icons.risky
}

private class PickerIcons(
    val inbox: ImageVector,
    val important: ImageVector,
    val waiting: ImageVector,
    val unread: ImageVector,
    val star: ImageVector,
    val send: ImageVector,
    val mail: ImageVector,
    val junk: ImageVector,
    val risky: ImageVector,
    val folder: ImageVector,
    val chevron: ImageVector,
    val reply: ImageVector,
)

/**
 * Bottom sheet that switches what the list shows: views, AI categories, labels, and each mailbox with
 * its folders. Counters come from /api/v1/stats and the accounts/folders lists.
 */
@Composable
internal fun ViewPicker(
    show: Boolean,
    nav: MailNav,
    current: MailFilter,
    lang: SearchLang,
    onPick: (MailFilter) -> Unit,
    onDismiss: () -> Unit,
) {
    OverlayBottomSheet(show = show, onDismissRequest = onDismiss) {
        PickerBody(nav, current, lang, onPick)
    }
}

@Composable
private fun PickerBody(nav: MailNav, current: MailFilter, lang: SearchLang, onPick: (MailFilter) -> Unit) {
    val icons =
        PickerIcons(
            inbox = DamailIcons.Inbox,
            important = DamailIcons.Important,
            waiting = DamailIcons.Waiting,
            unread = DamailIcons.MarkUnread,
            star = DamailIcons.Star,
            send = DamailIcons.Send,
            mail = DamailIcons.Mail,
            junk = DamailIcons.Junk,
            risky = DamailIcons.Shield,
            folder = DamailIcons.Folder,
            chevron = DamailIcons.ExpandMore,
            reply = DamailIcons.Reply,
        )
    val views: List<MailView?> =
        remember(nav) {
            buildList {
                add(MailView.Inbox)
                add(MailView.Important)
                add(null) // needs reply: an inbox search, no view of its own
                add(MailView.Waiting)
                add(MailView.Unread)
                add(MailView.Starred)
                add(MailView.Sent)
                if (nav.hasExtraFolders) add(MailView.All)
                if (nav.hasJunk) add(MailView.Junk)
                add(MailView.Risky)
            }
        }
    // Important and spam have their own views / are not worth a list of their own; the web hides them too.
    val categories = remember(nav) { nav.categories.filter { it.key != "important" && it.key != "spam" } }
    val labels = remember(nav) { nav.labels.filter { it.pinned } }
    val sheetCard = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.secondaryContainer)
    val cardModifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Card(modifier = cardModifier.padding(top = 8.dp), insideMargin = PaddingValues(), colors = sheetCard) {
            views.forEach { view ->
                val filter = if (view != null) MailFilter(view = view) else NeedsReplyFilter
                PickerRow(
                    title = stringResource(if (view != null) viewTitleRes(view) else R.string.mail_flag_is_needs_reply),
                    selected = current.sameList(filter),
                    count = view?.let { viewCount(it, nav) },
                    lang = lang,
                    onClick = { onPick(filter) },
                    leading = {
                        Icon(
                            if (view !=
                                null
                            ) {
                                viewIcon(view, icons)
                            } else {
                                icons.reply
                            },
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                    },
                )
            }
        }
        if (categories.isNotEmpty()) {
            SmallTitle(text = stringResource(R.string.mail_section_categories))
            Card(modifier = cardModifier, insideMargin = PaddingValues(), colors = sheetCard) {
                categories.forEach { category ->
                    val filter = MailFilter(view = MailView.All, query = categoryQuery(category.key))
                    val stats = nav.stats?.categories?.get(category.key)
                    PickerRow(
                        title = category.name.ifBlank { category.key },
                        selected = current.sameList(filter),
                        count = stats?.let { unreadOrTotal(it.unread, it.total) },
                        lang = lang,
                        onClick = { onPick(filter) },
                        leading = { Dot(ServerColors.parse(category.color)) },
                    )
                }
            }
        }
        if (labels.isNotEmpty()) {
            SmallTitle(text = stringResource(R.string.mail_section_labels))
            Card(modifier = cardModifier, insideMargin = PaddingValues(), colors = sheetCard) {
                labels.forEach { label ->
                    val name = label.displayName(lang)
                    val filter = MailFilter(view = MailView.All, query = labelQuery(name))
                    val stats = nav.stats?.labels?.get(label.id.toString())
                    PickerRow(
                        title = name,
                        selected = current.sameList(filter),
                        count = unreadOrTotal(stats?.unread ?: label.unread, stats?.total ?: label.total),
                        lang = lang,
                        onClick = { onPick(filter) },
                        leading = { Dot(ServerColors.parse(label.color, MiuixTheme.colorScheme.primary)) },
                    )
                }
            }
        }
        if (nav.accounts.isNotEmpty()) {
            SmallTitle(text = stringResource(R.string.mail_section_accounts))
            nav.accounts.forEach { account ->
                AccountCard(nav, account.id, current, lang, icons, cardModifier, sheetCard, onPick)
            }
        }
    }
}

@Composable
private fun AccountCard(
    nav: MailNav,
    accountId: Long,
    current: MailFilter,
    lang: SearchLang,
    icons: PickerIcons,
    modifier: Modifier,
    colors: CardColors,
    onPick: (MailFilter) -> Unit,
) {
    val account = nav.accountById[accountId] ?: return
    var expanded by remember(accountId) { mutableStateOf(false) }
    val inbox = MailFilter(view = null, accountId = accountId)
    val selectedInside = current.accountId == accountId || nav.folderById[current.folderId]?.accountId == accountId
    val attention = account.status == AccountStatus.Error
    Card(modifier = modifier, insideMargin = PaddingValues(), colors = colors) {
        PickerRow(
            title = account.name.ifBlank { account.email },
            selected = current.sameList(inbox),
            count = unreadOrTotal(account.inboxUnread, 0),
            lang = lang,
            onClick = { onPick(inbox) },
            leading = { Dot(if (attention) MiuixTheme.colorScheme.error else ServerColors.forAccount(account.id, account.color)) },
            trailing = {
                IconButton(onClick = { expanded = !expanded }) {
                    Icon(
                        icons.chevron,
                        contentDescription = account.name.ifBlank {
                            account.email
                        },
                        modifier = Modifier.rotate(
                            if (expanded ||
                                selectedInside
                            ) {
                                180f
                            } else {
                                0f
                            },
                        ),
                    )
                }
            },
        )
        if (expanded || selectedInside) {
            nav.syncedFolders(accountId).filterNot { it.isInbox() }.forEach { folder ->
                val filter = MailFilter(view = null, folderId = folder.id)
                PickerRow(
                    title = folderName(folder),
                    selected = current.sameList(filter),
                    count = unreadOrTotal(folder.unreadCount, folder.localCount, unreadless = folder.specialUse in UnreadlessFolders),
                    lang = lang,
                    onClick = { onPick(filter) },
                    leading = { Icon(icons.folder, contentDescription = null, modifier = Modifier.size(20.dp)) },
                    indent = true,
                )
            }
        }
    }
}

@Composable
private fun PickerRow(
    title: String,
    selected: Boolean,
    count: NavCount?,
    lang: SearchLang,
    onClick: () -> Unit,
    leading: @Composable () -> Unit,
    trailing: @Composable (() -> Unit)? = null,
    indent: Boolean = false,
) {
    BasicComponent(
        modifier = if (indent) Modifier.padding(start = 20.dp) else Modifier,
        startAction = { Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) { leading() } },
        endActions = {
            if (count != null) {
                Text(
                    shortCount(count.n, lang),
                    fontSize = 14.sp,
                    fontWeight = if (count.level == CountLevel.Total) FontWeight.Normal else FontWeight.SemiBold,
                    color =
                    when (count.level) {
                        CountLevel.Total -> MiuixTheme.colorScheme.onSurfaceVariantSummary
                        CountLevel.Unread -> MiuixTheme.colorScheme.primary
                        CountLevel.Warning -> MiuixTheme.colorScheme.error
                    },
                )
            }
            trailing?.invoke()
        },
        onClick = onClick,
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(
            title,
            fontSize = MiuixTheme.textStyles.headline1.fontSize,
            fontWeight = FontWeight.Medium,
            color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun Dot(color: Color) {
    Box(Modifier.size(10.dp).background(color, CircleShape))
}
