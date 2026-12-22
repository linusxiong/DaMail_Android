package app.damail.android.core.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.R
import app.damail.android.core.ui.theme.LocalDarkTheme
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * An iOS alert: a small card in the middle of the screen, centered title and message, two capsules of equal width.
 * [destructive]: the confirming button is grey with a red label instead of the primary color. [content] sits between the
 * message and the buttons and keeps its own space above. Tapping outside and the back gesture call [onDismissRequest].
 *
 * Every dialog is one of these: miuix paints its own in the page color, black in the dark theme, so on a dimmed black page
 * they would have no edge at all.
 */
@Composable
fun AppAlert(
    show: Boolean,
    title: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    message: String? = null,
    dismissText: String = stringResource(R.string.common_cancel),
    onDismiss: () -> Unit = onDismissRequest,
    destructive: Boolean = false,
    confirmEnabled: Boolean = true,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val colors = MiuixTheme.colorScheme
    OverlayDialog(
        show = show,
        modifier = modifier,
        // The page behind is black in the dark theme: the alert has to be a step lighter than a card to stand out.
        backgroundColor = if (LocalDarkTheme.current) colors.surfaceContainerHigh else colors.surfaceContainer,
        onDismissRequest = onDismissRequest,
        outsideMargin = DpSize(24.dp, 24.dp),
        insideMargin = DpSize(18.dp, 18.dp),
        maxWidth = 320.dp,
        // Centered and scaled in, as on a large screen, instead of sliding up from the bottom.
        largeScreen = true,
        cornerRadius = 34.dp,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Text(
                title,
                modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 6.dp).semantics { heading() },
                fontSize = 17.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            if (!message.isNullOrEmpty()) {
                Text(
                    message,
                    modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 6.dp),
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    color = colors.onSurfaceVariantSummary,
                    textAlign = TextAlign.Center,
                )
            }
            content?.invoke(this)
            Row(Modifier.fillMaxWidth().padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CapsuleButton(dismissText, onDismiss, Modifier.weight(1f), style = CapsuleStyle.Gray, height = 48.dp)
                CapsuleButton(
                    confirmText,
                    // Once: the button is still there while the card animates out, and a second tap would do it again.
                    { if (show) onConfirm() },
                    Modifier.weight(1f),
                    enabled = confirmEnabled,
                    style = if (destructive) CapsuleStyle.Gray else CapsuleStyle.Filled,
                    height = 48.dp,
                    textColor = if (destructive) colors.error else Color.Unspecified,
                )
            }
        }
    }
}
