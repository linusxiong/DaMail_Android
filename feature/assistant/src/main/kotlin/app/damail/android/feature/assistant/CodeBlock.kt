package app.damail.android.feature.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.theme.DamailIcons
import com.mikepenz.markdown.compose.LocalMarkdownColors
import com.mikepenz.markdown.compose.LocalMarkdownDimens
import com.mikepenz.markdown.compose.LocalMarkdownTypography
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as CoreR

/**
 * A fenced or indented code block: a rounded container with a header (the language, when the fence names
 * one, and a copy button) above the code. The code is monospace, never wrapped, and scrolls sideways.
 * No syntax highlighting: it would need a library for little gain on a phone.
 */
@Composable
internal fun AssistantCodeBlock(code: String, language: String?) {
    val colors = LocalMarkdownColors.current
    val onCopy = LocalCodeCopy.current
    val shape = RoundedCornerShape(LocalMarkdownDimens.current.codeBackgroundCornerSize)
    val label = remember(language) { language?.trim().orEmpty() }
    Column(Modifier.fillMaxWidth().clip(shape).background(colors.codeBackground)) {
        Row(
            Modifier.fillMaxWidth().padding(start = HEADER_START),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                label,
                Modifier.weight(1f),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(onClick = { onCopy(code) }, minWidth = HEADER_HEIGHT, minHeight = HEADER_HEIGHT) {
                Icon(
                    DamailIcons.Copy,
                    contentDescription = stringResource(CoreR.string.common_copy),
                    modifier = Modifier.size(18.dp),
                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
            }
        }
        Text(
            code,
            Modifier.horizontalScroll(rememberScrollState()).padding(start = CODE_PADDING, end = CODE_PADDING, bottom = CODE_PADDING),
            color = colors.text,
            style = LocalMarkdownTypography.current.code,
            softWrap = false,
        )
    }
}

private val HEADER_HEIGHT = 40.dp
private val HEADER_START = 14.dp
private val CODE_PADDING = 14.dp
