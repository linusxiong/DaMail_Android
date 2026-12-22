package app.damail.android.feature.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.component.GroupDefaults
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.component.rowDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val ContentWidth = Modifier.fillMaxWidth().widthIn(max = 480.dp)

/**
 * One step of the setup, like the first run of an iPhone: a large symbol and title in the middle, [content] (cards of
 * input rows) under them, and [buttons] at the bottom edge, which rise with the keyboard. The content scrolls when it does
 * not fit. [detail] is the one line of data a step may show (the host).
 */
@Composable
internal fun SetupPage(
    icon: ImageVector,
    title: String,
    onBack: (() -> Unit)?,
    buttons: @Composable ColumnScope.() -> Unit,
    detail: String? = null,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    PageScaffold(title = "", onBack = onBack, largeTitle = false) { padding ->
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
            ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(top = padding.calculateTopPadding(), bottom = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(68.dp), tint = MiuixTheme.colorScheme.primary)
                SetupTitle(title, Modifier.padding(top = 10.dp))
                if (detail != null) {
                    Text(
                        detail,
                        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 6.dp),
                        fontSize = 17.sp,
                        lineHeight = 22.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        textAlign = TextAlign.Center,
                    )
                }
                Column(ContentWidth.padding(top = 28.dp), content = content)
            }
            SetupButtons(buttons)
        }
    }
}

@Composable
internal fun SetupTitle(title: String, modifier: Modifier = Modifier) {
    Text(
        title,
        modifier = modifier.padding(horizontal = 24.dp).semantics { heading() },
        fontSize = 34.sp,
        lineHeight = 41.sp,
        letterSpacing = (-0.01).em,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
    )
}

/** The main button and, under it, the secondary one. */
@Composable
internal fun SetupButtons(buttons: @Composable ColumnScope.() -> Unit) {
    Column(
        ContentWidth.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        content = buttons,
    )
}

/** A red line under a card; scrolls itself into view, because the keyboard is usually still open when it appears. */
@Composable
internal fun SetupError(text: String) {
    val intoView = remember { BringIntoViewRequester() }
    LaunchedEffect(text) { intoView.bringIntoView() }
    Text(
        text,
        modifier = Modifier.fillMaxWidth().bringIntoViewRequester(intoView).padding(horizontal = 34.dp).padding(top = 10.dp, bottom = 4.dp),
        fontSize = 15.sp,
        lineHeight = 20.sp,
        color = MiuixTheme.colorScheme.error,
    )
}

/**
 * A row of a card that takes text: [label] at the start and the field after it, or the field alone. [labelWidth] keeps the
 * fields of one card in line; it is a text size, so it grows with the font.
 */
@Composable
internal fun InputRow(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    keyboardOptions: KeyboardOptions,
    modifier: Modifier = Modifier,
    labelWidth: TextUnit = TextUnit.Unspecified,
    placeholder: String = "",
    secret: Boolean = false,
    onGo: () -> Unit = {},
    divider: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .rowDivider(divider)
            .heightIn(min = GroupDefaults.RowHeight)
            .padding(horizontal = GroupDefaults.Inset),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (labelWidth != TextUnit.Unspecified) {
            Text(
                label,
                modifier = Modifier.width(with(LocalDensity.current) { labelWidth.toDp() }),
                fontSize = 17.sp,
                lineHeight = 22.sp,
            )
        }
        TextField(
            value = value,
            onValueChange = onValueChange,
            // The visible label is a separate text (or missing): name the field itself for TalkBack.
            modifier = Modifier.weight(1f).semantics { contentDescription = label },
            insideMargin = DpSize(0.dp, 14.dp),
            // The card is the field: no box and no focus border of its own.
            colors = TextFieldDefaults.textFieldColors(backgroundColor = Color.Transparent, borderColor = Color.Transparent),
            cornerRadius = 0.dp,
            label = placeholder,
            useLabelAsPlaceholder = true,
            textStyle = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, color = MiuixTheme.colorScheme.onSurface),
            singleLine = true,
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = if (secret) keyboardOptions.copy(keyboardType = KeyboardType.Password) else keyboardOptions,
            keyboardActions = KeyboardActions(onGo = { onGo() }),
            cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
        )
        if (trailing != null) Box(Modifier.padding(start = 8.dp)) { trailing() }
    }
}
