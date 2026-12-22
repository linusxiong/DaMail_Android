package app.damail.android.feature.mail.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.component.PageToolbarDefaults
import app.damail.android.core.ui.component.glass.GlassDefaults
import app.damail.android.core.ui.component.glass.GlassIconButton
import app.damail.android.core.ui.component.glass.glass
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.theme.LocalPageColor
import app.damail.android.feature.mail.R
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as UiR

/** One condition of the submitted query, in the spelling of the UI language. */
internal data class Condition(val index: Int, val label: String)

/** The words of [query] as conditions. None for a single plain word: the field shows it and clears it already. */
internal fun conditionsOf(query: String, lang: SearchLang): List<Condition> {
    val tokens = tokenize(query)
    if (tokens.size == 1 && tokens[0].key == null) return emptyList()
    return tokens.mapIndexed { index, token -> Condition(index, localizeQuery(token.text, lang)) }
}

/**
 * The bar the whole page is driven from: the field where a list has its search capsule (same height, margins and gap),
 * a round button that closes the page, and the [conditions] of the shown results as small capsules above. It rides on
 * the keyboard: the insets are read while it is measured, so it moves with them frame by frame.
 */
@Composable
internal fun SearchBottomBar(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    aiMode: Boolean,
    conditions: List<Condition>,
    onRemoveCondition: (Condition) -> Unit,
    onSearch: () -> Unit,
    onAi: () -> Unit,
    onClear: () -> Unit,
    onClose: () -> Unit,
    fieldFocus: FocusRequester,
    onFocusChange: (Boolean) -> Unit,
) {
    val insets =
        WindowInsets.navigationBars.union(WindowInsets.ime).union(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
    Column(Modifier.fillMaxWidth().bottomFade(LocalPageColor.current).windowInsetsPadding(insets)) {
        if (conditions.isEmpty()) {
            Box(Modifier.height(PageToolbarDefaults.ContentGap))
        } else {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = PageToolbarDefaults.SideMargin),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                conditions.forEach { ConditionPill(it.label, onRemove = { onRemoveCondition(it) }) }
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = PageToolbarDefaults.SideMargin)
                .padding(bottom = PageToolbarDefaults.BottomGap),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SearchField(
                value,
                onValueChange,
                aiMode,
                onSearch,
                onAi,
                onClear,
                modifier = Modifier.weight(1f),
                inputModifier = Modifier.focusRequester(fieldFocus).onFocusChanged { onFocusChange(it.isFocused) },
            )
            GlassIconButton(
                DamailIcons.Close,
                stringResource(R.string.mail_search_close),
                onClose,
                size = GlassDefaults.ToolbarButton,
            )
        }
    }
}

/** Rows dissolve into the page color before they reach the field, and stay hidden down to the edge of the screen. */
private fun Modifier.bottomFade(pageColor: Color): Modifier = drawWithCache {
    val fade =
        Brush.verticalGradient(
            0f to pageColor.copy(alpha = 0f),
            0.55f to pageColor.copy(alpha = 0.7f),
            1f to pageColor.copy(alpha = 0.96f),
            startY = 0f,
            endY = PageToolbarDefaults.Occupied.toPx(),
        )
    onDrawBehind { drawRect(fade) }
}

@Composable
private fun SearchField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    aiMode: Boolean,
    onSearch: () -> Unit,
    onAi: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier,
    inputModifier: Modifier,
) {
    val colors = MiuixTheme.colorScheme
    // Same metrics as GlassSearchButton, the capsule this field grows out of.
    Row(modifier.glass().heightIn(min = GlassDefaults.ToolbarButton), verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = inputModifier.weight(1f),
            textStyle = TextStyle(color = colors.onSurface, fontSize = 16.sp),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            cursorBrush = SolidColor(colors.primary),
            decorationBox = { field ->
                Row(
                    Modifier.heightIn(min = GlassDefaults.ToolbarButton).padding(start = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(DamailIcons.Search, contentDescription = null, modifier = Modifier.size(22.dp), tint = colors.onSurface)
                    Box(Modifier.weight(1f)) {
                        if (value.text.isEmpty()) {
                            Text(
                                stringResource(UiR.string.common_search),
                                fontSize = 16.sp,
                                color = colors.onSurfaceVariantSummary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        field()
                    }
                }
            },
        )
        if (value.text.isNotEmpty()) {
            FieldButton(stringResource(R.string.mail_search_clear), onClear) {
                Box(
                    Modifier.size(20.dp).background(colors.onSurfaceVariantActions, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(DamailIcons.Close, contentDescription = null, modifier = Modifier.size(14.dp), tint = LocalPageColor.current)
                }
            }
        }
        val aiEnabled = aiMode || value.text.isNotBlank()
        FieldButton(stringResource(R.string.mail_ai_search), onAi, enabled = aiEnabled) {
            Icon(
                DamailIcons.Sparkle,
                contentDescription = null,
                modifier = Modifier.size(22.dp).alpha(if (aiEnabled) 1f else 0.35f),
                tint = if (aiMode) colors.primary else colors.onSurface,
            )
        }
    }
}

@Composable
private fun FieldButton(description: String, onClick: () -> Unit, enabled: Boolean = true, icon: @Composable () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier
            .size(GlassDefaults.ToolbarButton)
            .clip(CircleShape)
            .clickable(source, null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { icon() }
}

/** A condition of the results: tap to drop it. Looks 34 dp tall, takes touches over 48 dp. */
@Composable
private fun ConditionPill(label: String, onRemove: () -> Unit) {
    val remove = stringResource(R.string.mail_search_remove_condition, label)
    val colors = MiuixTheme.colorScheme
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .clickable(remember { MutableInteractionSource() }, null, onClickLabel = remove, role = Role.Button, onClick = onRemove),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.glass().heightIn(min = 34.dp).padding(start = 14.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                label,
                modifier = Modifier.widthIn(max = 240.dp),
                fontSize = 14.sp,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(DamailIcons.Close, contentDescription = remove, modifier = Modifier.size(14.dp), tint = colors.onSurfaceVariantSummary)
        }
    }
}
