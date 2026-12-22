package app.damail.android.feature.mail.tabs

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.data.settings.InboxTabColor
import app.damail.android.core.data.settings.InboxTabIcon
import app.damail.android.core.data.settings.InboxTabSpec
import app.damail.android.core.ui.component.GroupCard
import app.damail.android.core.ui.component.GroupDefaults
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.mail.R
import kotlinx.coroutines.flow.drop
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Longest name of a tab. */
internal const val MAX_TAB_NAME = 20

private const val COLORS_PER_ROW = 5
private const val ICONS_PER_ROW = 5
private val TouchSize = 48.dp
private val DotSize = 36.dp
private val FieldHeight = 48.dp

/** The tab as it will look over the inbox, and its name. */
@Composable
internal fun LookCard(tab: InboxTabSpec, isNew: Boolean, onName: (text: String, builtIn: String) -> Unit) {
    val title = tab.title()
    val builtIn = tab.copy(name = null).title()
    GroupCard(Modifier.padding(top = 8.dp)) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = GroupDefaults.Inset, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            TabCapsule(tab, title)
            // Another language, another text to start from.
            key(builtIn) { NameField(title, isNew) { onName(it, builtIn) } }
        }
    }
}

/** The selected tab of the row over the inbox (`CategoryTabs`), at rest. A picture: the field under it says the name. */
@Composable
private fun TabCapsule(tab: InboxTabSpec, title: String) {
    val color = animateColorAsState(tab.color.color, label = "tab color")
    Row(
        Modifier
            .clearAndSetSemantics { }
            .height(40.dp)
            .widthIn(min = 150.dp)
            .clip(CircleShape)
            .drawBehind { drawRect(color.value) }
            .padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(tab.icon.vector, contentDescription = null, modifier = Modifier.size(22.dp), tint = Color.White)
        if (title.isNotEmpty()) {
            Text(
                title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** An emptied field keeps nothing: it shows the name the tab still has and takes it back when it is left. */
@Composable
private fun NameField(title: String, isNew: Boolean, onName: (String) -> Unit) {
    val colors = MiuixTheme.colorScheme
    val label = stringResource(R.string.mail_tabs_name)
    val field = rememberTextFieldState(title)
    val focus = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    ReportName(field, onName)
    BasicTextField(
        state = field,
        modifier =
        Modifier
            .fillMaxWidth()
            .semantics { contentDescription = label }
            .onFocusChanged {
                if (focused && !it.isFocused && field.text.isBlank()) field.setTextAndPlaceCursorAtEnd(title)
                focused = it.isFocused
            },
        textStyle =
        MiuixTheme.textStyles.main.copy(
            color = colors.onSurface,
            fontSize = 17.sp,
            lineHeight = 22.sp,
            textAlign = TextAlign.Center,
        ),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        onKeyboardAction = { focus.clearFocus() },
        lineLimits = TextFieldLineLimits.SingleLine,
        cursorBrush = SolidColor(colors.primary),
        decorator = { input ->
            Box(
                Modifier.fillMaxWidth().heightIn(min = FieldHeight).background(colors.secondaryContainer, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.fillMaxWidth().padding(horizontal = FieldHeight, vertical = 8.dp), contentAlignment = Alignment.Center) {
                    if (field.text.isEmpty()) {
                        Text(
                            if (isNew) label else title,
                            fontSize = 17.sp,
                            lineHeight = 22.sp,
                            color = colors.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    input()
                }
                if (focused && field.text.isNotEmpty()) {
                    ClearButton(Modifier.align(Alignment.CenterEnd)) { field.clearText() }
                }
            }
        },
    )
}

@Composable
private fun ClearButton(modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(FieldHeight).clip(CircleShape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            DamailIcons.Close,
            contentDescription = stringResource(R.string.mail_search_clear),
            modifier = Modifier.size(20.dp),
            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

/** Passes on what was typed, never the text the field starts with, and cuts it at [MAX_TAB_NAME]. */
@Composable
private fun ReportName(field: TextFieldState, onName: (String) -> Unit) {
    val latest by rememberUpdatedState(onName)
    LaunchedEffect(field) {
        snapshotFlow { field.text.toString() to (field.composition != null) }.drop(1).collect { (text, composing) ->
            val name = shortened(text)
            // Pinyin that is still being typed is longer than the characters it becomes: cut only what is final.
            if (name != text && !composing) field.edit { replace(name.length, length, "") }
            latest(name)
        }
    }
}

/** At most [MAX_TAB_NAME] characters, without half an emoji at the end. */
internal fun shortened(name: String): String {
    val cut = name.take(MAX_TAB_NAME)
    return if (cut.length < name.length && cut.last().isHighSurrogate()) cut.dropLast(1) else cut
}

@Composable
internal fun ColorCard(selected: InboxTabColor, onSelect: (InboxTabColor) -> Unit) {
    ChoiceGrid(InboxTabColor.entries, COLORS_PER_ROW) { color ->
        ChoiceDot(stringResource(color.nameRes), color == selected, { onSelect(color) }) {
            Box(Modifier.size(DotSize).background(color.color, CircleShape), contentAlignment = Alignment.Center) {
                if (color == selected) {
                    Icon(
                        DamailIcons.Check,
                        contentDescription = null,
                        tint = if (color.color.luminance() > 0.5f) Color.Black else Color.White,
                    )
                }
            }
        }
    }
}

@Composable
internal fun IconCard(selected: InboxTabIcon, color: Color, onSelect: (InboxTabIcon) -> Unit) {
    val colors = MiuixTheme.colorScheme
    ChoiceGrid(InboxTabIcon.entries, ICONS_PER_ROW) { icon ->
        val on = icon == selected
        ChoiceDot(stringResource(icon.nameRes), on, { onSelect(icon) }) {
            Box(
                Modifier.size(DotSize).background(if (on) color else colors.secondaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    icon.vector,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = if (on) Color.White else colors.onSurfaceVariantSummary,
                )
            }
        }
    }
}

/** A card of round choices, [perRow] in a row; a short last row stays on the columns of the others. */
@Composable
private fun <T> ChoiceGrid(choices: List<T>, perRow: Int, choice: @Composable (T) -> Unit) {
    GroupCard(Modifier.padding(top = GroupDefaults.Gap)) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp).selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            choices.chunked(perRow).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                    row.forEach { choice(it) }
                    repeat(perRow - row.size) { Spacer(Modifier.size(TouchSize)) }
                }
            }
        }
    }
}

@Composable
private fun ChoiceDot(name: String, selected: Boolean, onClick: () -> Unit, picture: @Composable () -> Unit) {
    Box(
        Modifier
            .size(TouchSize)
            .clip(CircleShape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) { picture() }
}
