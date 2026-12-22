package app.damail.android.feature.mail.mailboxes

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.ui.component.GroupDefaults
import app.damail.android.core.ui.component.GroupHeader
import app.damail.android.core.ui.component.GroupItem
import app.damail.android.core.ui.component.GroupRow
import app.damail.android.core.ui.component.PageMargin
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.component.PageStyle
import app.damail.android.core.ui.component.PullRefresh
import app.damail.android.core.ui.component.RowChevron
import app.damail.android.core.ui.component.glass.GlassTextButton
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.MainTab
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.ScrollToTopOnTabReselect
import app.damail.android.core.ui.theme.AppleColors
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.mail.R
import app.damail.android.feature.mail.component.CountLevel
import app.damail.android.feature.mail.component.EventToasts
import app.damail.android.feature.mail.component.NavCount
import app.damail.android.feature.mail.component.rememberSearchLang
import app.damail.android.feature.mail.component.shortCount
import app.damail.android.feature.mail.component.updatedText
import app.damail.android.feature.mail.data.mailRepository
import app.damail.android.feature.mail.search.SearchLang
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt
import app.damail.android.core.ui.R as UiR

/** How far a row moves aside for its tick in edit mode. */
private val CheckSlot = 36.dp
private val CheckSize = 26.dp

/** Per level of nested folders. */
private val IndentStep = 20.dp

/** Rows that cannot be edited step back in edit mode. */
private const val DIMMED = 0.6f

private val EditSpec = spring(dampingRatio = 1f, stiffness = 380f, visibilityThreshold = 0.001f)
private val FoldSpec = spring(dampingRatio = 1f, stiffness = 380f, visibilityThreshold = IntOffset.VisibilityThreshold)

/**
 * The mail tab, after Apple Mail's "Mailboxes": the smart mailboxes in one card, a foldable section per mailbox with
 * its folders, then labels and categories. A row opens its list; "Edit" picks which smart mailboxes are shown;
 * pulling down syncs every mailbox.
 */
@Composable
internal fun MailboxesScreen(bottomInset: Dp) {
    val vm = graphViewModel { graph -> MailboxesViewModel(graph.mailRepository(), graph.settingsStore, graph.liveEvents.events) }
    val state by vm.state.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    var editing by rememberSaveable { mutableStateOf(false) }

    // All tabs stay composed: only the one in front may take the back gesture.
    BackHandler(enabled = editing && navigator.tab == MainTab.Mail) { editing = false }
    LifecycleResumeEffect(vm) {
        vm.onResume()
        onPauseOrDispose {}
    }
    EventToasts(vm.events)

    PageScaffold(
        title = stringResource(R.string.mail_section_accounts),
        subtitle = updatedText(state.nav, state.syncing),
        onBack = null,
        style = PageStyle.Grouped,
        bottomInset = bottomInset,
        groupActions = false,
        actions = {
            GlassTextButton(
                text = stringResource(if (editing) UiR.string.common_done else R.string.mail_edit),
                onClick = { editing = !editing },
                prominent = editing,
            )
        },
    ) { padding ->
        PullRefresh(onRefresh = vm::sync, contentPadding = padding) {
            MailboxList(state, editing, padding, onOpen = navigator::push, onShow = vm::setShown)
        }
    }
}

@Composable
private fun MailboxList(
    state: MailboxesUiState,
    editing: Boolean,
    padding: PaddingValues,
    onOpen: (Route) -> Unit,
    onShow: (String, Boolean) -> Unit,
) {
    val lang = rememberSearchLang()
    val resources = LocalResources.current

    // One animation for the whole page, read by the rows while they are laid out and drawn: the ticks slide in and the
    // hidden mailboxes unfold together, so the card stays in one piece.
    val edit = animateFloatAsState(if (editing) 1f else 0f, EditSpec, label = "edit")
    val editProgress = remember(edit) { { edit.value } }
    val atRest by remember(edit) { derivedStateOf { edit.value == 0f } }
    val moving by remember(edit) { derivedStateOf { edit.value != 0f && edit.value != 1f } }
    val inEdit = editing || !atRest

    var expanded by rememberSaveable { mutableStateOf(emptyMap<String, Boolean>()) }
    val entries =
        remember(state.nav, state.hidden, inEdit, expanded, lang, resources) {
            state.hidden?.let { mailboxEntries(state.nav, it, inEdit, expanded, lang, resources) }.orEmpty()
        }
    val onFold = remember { { section: MailboxEntry.Section -> expanded = expanded + (section.key to !section.expanded) } }

    val listState = rememberLazyListState()
    ScrollToTopOnTabReselect(listState)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + GroupDefaults.Gap),
    ) {
        items(entries, key = { it.key }, contentType = { it.type }) { entry ->
            // Sections fold by moving items. The card above them changes height frame by frame while edit mode comes
            // and goes; what is below must follow it exactly then.
            val item = Modifier.animateItem(placementSpec = if (moving) null else FoldSpec)
            when (entry) {
                is MailboxEntry.Section -> SectionHeader(entry, onFold, item)

                is MailboxEntry.Row -> {
                    val smart = entry.check != MailboxCheck.None
                    MailboxRow(
                        entry,
                        lang,
                        editing,
                        inEdit,
                        editProgress,
                        onOpen,
                        onShow,
                        if (smart) Modifier.unfoldWithEdit(entry, editProgress) else item,
                    )
                }
            }
        }
    }
}

/** The title of a foldable card. The whole line folds it, so the target is as wide as the page. */
@Composable
private fun SectionHeader(section: MailboxEntry.Section, onFold: (MailboxEntry.Section) -> Unit, modifier: Modifier) {
    val angle = animateFloatAsState(if (section.expanded) 90f else 0f, label = "fold")
    val fold = {
        onFold(section)
        true
    }
    GroupHeader(
        section.title,
        modifier
            .clickable(interactionSource = null, indication = null, role = Role.Button) { onFold(section) }
            .semantics { if (section.expanded) collapse(action = fold) else expand(action = fold) },
        badge = {
            if (section.failed) {
                Icon(
                    DamailIcons.Warning,
                    contentDescription = stringResource(R.string.mail_sync_failed),
                    modifier = Modifier.padding(horizontal = 6.dp).size(18.dp),
                    tint = MiuixTheme.colorScheme.error,
                )
            }
        },
        trailing = {
            Icon(
                DamailIcons.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(24.dp).graphicsLayer { rotationZ = angle.value },
                tint = MiuixTheme.colorScheme.primary,
            )
        },
    )
}

@Composable
private fun MailboxRow(
    row: MailboxEntry.Row,
    lang: SearchLang,
    editing: Boolean,
    inEdit: Boolean,
    editProgress: () -> Float,
    onOpen: (Route) -> Unit,
    onShow: (String, Boolean) -> Unit,
    modifier: Modifier,
) {
    val smart = row.check != MailboxCheck.None
    val action =
        when {
            !editing -> Modifier.clickable(role = Role.Button) { onOpen(row.route) }

            smart -> Modifier.toggleable(
                value = row.check != MailboxCheck.Hidden,
                enabled = row.check != MailboxCheck.Fixed,
                role = Role.Checkbox,
            ) { onShow(row.key, it) }

            else -> Modifier
        }
    GroupItem(first = row.first, last = row.last, modifier = modifier) {
        Box(
            Modifier
                .fillMaxWidth()
                .then(action)
                .then(if (smart) Modifier else Modifier.graphicsLayer { alpha = 1f - DIMMED * editProgress() }),
        ) {
            if (smart && inEdit) RowCheck(row.check, editProgress, Modifier.align(Alignment.CenterStart))
            GroupRow(
                title = row.title,
                modifier = Modifier.shiftStart { IndentStep * row.indent + if (smart) CheckSlot * editProgress() else 0.dp },
                leading = { RowIcon(row) },
                divider = !row.last,
                trailing = {
                    Row(
                        if (smart) Modifier.graphicsLayer { alpha = 1f - editProgress() } else Modifier,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        row.count?.let { Count(it, lang) }
                        RowChevron(Modifier.padding(start = 6.dp))
                    }
                },
            )
        }
    }
}

/**
 * A hidden mailbox grows from nothing as edit mode opens. The rounded end of the card is drawn where the card ends at
 * that moment, which may be inside the row that is last without the hidden ones ([MailboxEntry.Row.hiddenBelow]).
 */
private fun Modifier.unfoldWithEdit(row: MailboxEntry.Row, progress: () -> Float): Modifier {
    val hidden = row.check == MailboxCheck.Hidden
    val rowsBelow = row.hiddenBelow
    if (!hidden && rowsBelow == null) return this
    val card = Path()
    return drawWithContent {
        val p = progress()
        when {
            p == 1f -> drawContent()

            rowsBelow == null -> clipRect { this@drawWithContent.drawContent() }

            else -> {
                val margin = PageMargin.toPx()
                val corner = CornerRadius(GroupDefaults.Corner.toPx())
                val end = size.height + rowsBelow * GroupDefaults.RowHeight.toPx() * p
                card.rewind()
                // It starts well above the row: only the two bottom corners matter here.
                card.addRoundRect(
                    RoundRect(
                        margin,
                        -2 * corner.y,
                        size.width - margin,
                        end,
                        bottomLeftCornerRadius = corner,
                        bottomRightCornerRadius = corner,
                    ),
                )
                clipRect { clipPath(card) { this@drawWithContent.drawContent() } }
            }
        }
    }.layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val height = if (hidden) (placeable.height * progress()).roundToInt() else placeable.height
        layout(placeable.width, height) { placeable.place(0, 0) }
    }
}

/** Moves the content towards the end by [shift] and narrows it to match. Read while laying out only. */
private fun Modifier.shiftStart(shift: () -> Dp): Modifier = layout { measurable, constraints ->
    val x = shift().roundToPx()
    val width = (constraints.maxWidth - x).coerceAtLeast(0)
    val placeable = measurable.measure(constraints.copy(minWidth = minOf(constraints.minWidth, width), maxWidth = width))
    layout(placeable.width + x, placeable.height) { placeable.placeRelative(x, 0) }
}

/** The round tick of edit mode, sliding in from the edge of the card. */
@Composable
private fun RowCheck(check: MailboxCheck, progress: () -> Float, modifier: Modifier) {
    val on = check != MailboxCheck.Hidden
    Icon(
        if (on) DamailIcons.CheckCircleFilled else DamailIcons.Circle,
        contentDescription = null,
        modifier =
        modifier.padding(start = GroupDefaults.Inset - 2.dp).size(CheckSize).graphicsLayer {
            val p = progress()
            // The inbox cannot be switched off: its tick is there, but faint.
            alpha = if (check == MailboxCheck.Fixed) p * 0.4f else p
            translationX = (p - 1f) * CheckSlot.toPx()
        },
        tint = if (on) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantActions.copy(alpha = 0.7f),
    )
}

@Composable
private fun RowIcon(row: MailboxEntry.Row) {
    if (row.icon == MailboxIcon.Dot) {
        Box(Modifier.size(14.dp).background(row.color ?: MiuixTheme.colorScheme.primary, CircleShape))
    } else {
        Icon(row.icon.vector(), contentDescription = null, modifier = Modifier.size(26.dp), tint = row.icon.tint())
    }
}

@Composable
private fun Count(count: NavCount, lang: SearchLang) {
    Text(
        shortCount(count.n, lang),
        modifier = Modifier.padding(start = 12.dp),
        fontSize = 17.sp,
        lineHeight = 22.sp,
        // Unread mail stands out a little from a plain total.
        fontWeight = if (count.level == CountLevel.Total) FontWeight.Normal else FontWeight.SemiBold,
        color = if (count.level == CountLevel.Warning) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary,
        maxLines = 1,
    )
}

@Composable
private fun MailboxIcon.tint(): Color = when (this) {
    MailboxIcon.Flag -> AppleColors.Flag
    MailboxIcon.Risky -> AppleColors.Red
    else -> MiuixTheme.colorScheme.primary
}

@Composable
private fun MailboxIcon.vector(): ImageVector = when (this) {
    MailboxIcon.AllInboxes -> DamailIcons.AllInbox
    MailboxIcon.Inbox -> DamailIcons.Inbox
    MailboxIcon.Flag -> DamailIcons.Flag
    MailboxIcon.Important -> DamailIcons.Important
    MailboxIcon.Reply -> DamailIcons.Reply
    MailboxIcon.Waiting -> DamailIcons.Waiting
    MailboxIcon.Unread -> DamailIcons.MarkUnread
    MailboxIcon.Sent -> DamailIcons.Send
    MailboxIcon.Drafts -> DamailIcons.Draft
    MailboxIcon.AllMail -> DamailIcons.Mail
    MailboxIcon.Junk -> DamailIcons.Junk
    MailboxIcon.Risky -> DamailIcons.Shield
    MailboxIcon.Trash -> DamailIcons.Delete
    MailboxIcon.Archive -> DamailIcons.Archive
    MailboxIcon.Folder, MailboxIcon.Dot -> DamailIcons.Folder
}
