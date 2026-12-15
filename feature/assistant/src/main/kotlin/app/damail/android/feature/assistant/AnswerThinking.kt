package app.damail.android.feature.assistant

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.theme.DamailIcons
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Whole seconds the model thought, at least one: "Thought for 0 seconds" never reads well. */
internal fun thoughtSeconds(thinkingMs: Long): Int = ((thinkingMs + MILLIS_ROUNDING) / MILLIS_PER_SECOND).toInt().coerceAtLeast(1)

/**
 * What the model thought before answering, collapsed to one line like Claude's "Thought for 12 seconds"
 * (or "Thought process" when the duration is unknown); tapping shows the text next to a thin bar.
 * Only finished answers get this: thinking text is never held in state while an answer streams (ADR 0012).
 */
@Composable
internal fun ThinkingBlock(thinking: String, thinkingMs: Long?, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    val subdued = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val title =
        if (thinkingMs == null) {
            stringResource(R.string.assistant_thought_process)
        } else {
            val seconds = thoughtSeconds(thinkingMs)
            pluralStringResource(R.plurals.assistant_thought_seconds, seconds, seconds)
        }
    Column(modifier) {
        Row(
            Modifier.clickable(role = Role.Button) { expanded = !expanded }.heightIn(min = 36.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(title, color = subdued, fontSize = 14.sp)
            Icon(
                DamailIcons.ExpandMore,
                contentDescription = null,
                Modifier.size(18.dp).rotate(if (expanded) EXPANDED_ROTATION else 0f),
                tint = subdued,
            )
        }
        if (expanded) {
            val bar = MiuixTheme.colorScheme.dividerLine
            Text(
                thinking.trim(),
                Modifier
                    .padding(top = 2.dp, bottom = 4.dp)
                    .drawBehind { drawRect(bar, size = Size(BAR_WIDTH.toPx(), size.height)) }
                    .padding(start = 12.dp),
                color = subdued,
                fontSize = 14.sp,
                lineHeight = 21.sp,
            )
        }
    }
}

private val BAR_WIDTH = 2.dp
private const val EXPANDED_ROTATION = 180f
private const val MILLIS_PER_SECOND = 1000L
private const val MILLIS_ROUNDING = 500L
