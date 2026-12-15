package app.damail.android.feature.reader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.Amount
import app.damail.android.core.model.Insight
import app.damail.android.core.model.Priority
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.reader.R
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

private val SmallActionSize = 32.dp
private val SmallGlyphSize = 18.dp

/** Pulls the right-hand icon back so its glyph, not its hit target, lines up with the card padding. */
private val SmallActionInset = 6.dp

/** What the insight card can do; one stable object per screen instead of a lambda per parameter. */
internal class InsightActions(
    val copy: (text: String) -> Unit,
    val reanalyze: () -> Unit,
    val dismissNeedsReply: () -> Unit,
    val restoreNeedsReply: () -> Unit,
)

/** AI summary with extracted facts; verification codes and tracking numbers copy with one tap. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun InsightCard(insight: Insight, reanalyzing: Boolean, actions: InsightActions, modifier: Modifier = Modifier) {
    val primary = MiuixTheme.colorScheme.primary
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val extracted = insight.extracted
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(DamailIcons.Sparkle, contentDescription = null, tint = primary, modifier = Modifier.size(18.dp))
                Text(
                    stringResource(R.string.reader_ai_summary),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    modifier = Modifier.weight(1f),
                )
                ActionIcon(
                    DamailIcons.Refresh,
                    stringResource(if (reanalyzing) R.string.reader_reanalyzing else R.string.reader_reanalyze),
                    actions.reanalyze,
                    busy = reanalyzing,
                    size = SmallActionSize,
                    glyph = SmallGlyphSize,
                    modifier = Modifier.offset(x = SmallActionInset),
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                if (insight.category.isNotBlank()) {
                    Tag(categoryName(insight.category), namedColor(CATEGORY_COLORS[insight.category], muted))
                }
                when (insight.priority) {
                    Priority.High -> Tag(stringResource(R.string.reader_priority_high), MiuixTheme.colorScheme.error)
                    Priority.Low -> Tag(stringResource(R.string.reader_priority_low), muted)
                    Priority.Normal -> Unit
                }
                if (insight.needsReply) {
                    Tag(stringResource(R.string.reader_needs_reply), Color(0xFFFA8C16))
                    ActionIcon(
                        DamailIcons.Close,
                        stringResource(R.string.reader_dismiss_needs_reply),
                        actions.dismissNeedsReply,
                        size = SmallActionSize,
                        glyph = SmallGlyphSize,
                    )
                } else if (insight.replyDismissed) {
                    Tag(stringResource(R.string.reader_reply_dismissed), muted)
                    ActionIcon(
                        DamailIcons.Undo,
                        stringResource(R.string.reader_restore_needs_reply),
                        actions.restoreNeedsReply,
                        size = SmallActionSize,
                        glyph = SmallGlyphSize,
                    )
                }
            }
            if (insight.summary.isNotBlank()) Text(insight.summary, fontSize = 14.sp)
            if (extracted.codes.isNotEmpty()) {
                FactRow(stringResource(R.string.reader_codes)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        extracted.codes.forEach { Copyable(it, large = true, onCopy = actions.copy) }
                    }
                }
            }
            if (extracted.amounts.isNotEmpty()) {
                val locale = LocalConfiguration.current.locales[0]
                FactRow(stringResource(R.string.reader_amounts)) {
                    Text(extracted.amounts.joinToString("; ") { formatAmount(it, locale) }, fontSize = 14.sp)
                }
            }
            extracted.dueDate?.takeIf {
                it.isNotBlank()
            }?.let { FactRow(stringResource(R.string.reader_due)) { Text(it, fontSize = 14.sp) } }
            if (extracted.trackingNumbers.isNotEmpty()) {
                FactRow(stringResource(R.string.reader_tracking)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        extracted.trackingNumbers.forEach { Copyable(it, large = false, onCopy = actions.copy) }
                    }
                }
            }
            if (extracted.actionItems.isNotEmpty()) {
                FactRow(stringResource(R.string.reader_todo)) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        extracted.actionItems.forEach { Text("• $it", fontSize = 14.sp) }
                    }
                }
            }
        }
    }
}

@Composable
private fun FactRow(label: String, content: @Composable () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.width(64.dp))
        Column(Modifier.weight(1f)) { content() }
    }
}

@Composable
private fun Copyable(text: String, large: Boolean, onCopy: (String) -> Unit) {
    Row(
        Modifier
            .defaultMinSize(minHeight = 36.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MiuixTheme.colorScheme.surfaceVariant)
            .clickable { onCopy(text) }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text,
            fontSize = if (large) 17.sp else 14.sp,
            fontWeight = if (large) FontWeight.SemiBold else FontWeight.Normal,
            fontFamily = FontFamily.Monospace,
            letterSpacing = if (large) 1.sp else 0.sp,
        )
        Icon(
            DamailIcons.Copy,
            contentDescription = stringResource(app.damail.android.core.ui.R.string.common_copy),
            modifier = Modifier.size(16.dp),
            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

@Composable
private fun categoryName(key: String): String = when (key) {
    "important" -> stringResource(R.string.reader_category_important)
    "work" -> stringResource(R.string.reader_category_work)
    "personal" -> stringResource(R.string.reader_category_personal)
    "finance" -> stringResource(R.string.reader_category_finance)
    "verification" -> stringResource(R.string.reader_category_verification)
    "shipping" -> stringResource(R.string.reader_category_shipping)
    "notification" -> stringResource(R.string.reader_category_notification)
    "social" -> stringResource(R.string.reader_category_social)
    "marketing" -> stringResource(R.string.reader_category_marketing)
    "spam" -> stringResource(R.string.reader_category_spam)
    else -> key
}

/** `¥1,200.00` in the device locale; the model sometimes returns a non-ISO currency code, which is shown as text. */
internal fun formatAmount(amount: Amount, locale: Locale): String {
    val value =
        runCatching {
            NumberFormat.getCurrencyInstance(locale).apply {
                currency = Currency.getInstance(amount.currency.uppercase())
            }.format(amount.value)
        }.getOrElse {
            "${amount.currency} ${NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 2 }.format(amount.value)}"
        }
    return amount.label?.takeIf { it.isNotBlank() }?.let { "$it $value" } ?: value
}
