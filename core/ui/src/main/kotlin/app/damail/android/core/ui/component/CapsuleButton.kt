package app.damail.android.core.ui.component

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

enum class CapsuleStyle {
    /** The one main action: primary color, white text. */
    Filled,

    /** An equal alternative beside it (the buttons of an alert). */
    Gray,

    /** A secondary action under it: text in the primary color, no background. */
    Plain,
}

/** A full-width style iOS button: a capsule with a 17 sp label. [textColor] overrides the label (red for a destructive action). */
@Composable
fun CapsuleButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: CapsuleStyle = CapsuleStyle.Filled,
    enabled: Boolean = true,
    height: Dp = 50.dp,
    textColor: Color = Color.Unspecified,
) {
    val colors = MiuixTheme.colorScheme
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        cornerRadius = height / 2,
        minHeight = height,
        insideMargin = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        colors =
        when (style) {
            CapsuleStyle.Filled -> ButtonDefaults.buttonColorsPrimary(contentColor = textColor.takeOrElse { colors.onPrimary })

            CapsuleStyle.Gray ->
                ButtonDefaults.buttonColors(
                    color = colors.secondaryContainerVariant,
                    disabledColor = colors.secondaryContainerVariant,
                    contentColor = textColor.takeOrElse { colors.onSurface },
                )

            CapsuleStyle.Plain ->
                ButtonDefaults.buttonColors(
                    color = Color.Transparent,
                    disabledColor = Color.Transparent,
                    contentColor = textColor.takeOrElse { colors.primary },
                )
        },
    ) {
        Text(
            text,
            fontSize = 17.sp,
            lineHeight = 22.sp,
            fontWeight = if (style == CapsuleStyle.Filled) FontWeight.SemiBold else FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
