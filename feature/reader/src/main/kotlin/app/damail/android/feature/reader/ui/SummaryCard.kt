package app.damail.android.feature.reader.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.Amount
import app.damail.android.core.model.Extracted
import app.damail.android.core.model.Insight
import app.damail.android.core.ui.component.rowDivider
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.reader.R
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale
import app.damail.android.core.ui.R as UiR

/** Corner of the cards between subject and body (summary, security warning). */
internal val CardCorner = 20.dp

private const val SUMMARY_LINES = 4

/** One thing the analysis pulled out of the mail. [copy]: what a tap puts on the clipboard, null for facts to read. */
private class Fact(val icon: ImageVector, val label: String, val text: String, val copy: String? = null, val code: Boolean = false)

/**
 * The summary card under the subject, and in it a row per extracted fact; codes and tracking numbers copy with one tap.
 * Nothing at all when the analysis had nothing to say (its category still shows as a label).
 */
@Composable
internal fun SummaryCard(insight: Insight, reanalyzing: Boolean, onCopy: (String) -> Unit, modifier: Modifier = Modifier) {
    val facts = factsOf(insight.extracted)
    if (insight.summary.isBlank() && facts.isEmpty() && !reanalyzing) return
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    var open by rememberSaveable(insight.createdAt) { mutableStateOf(false) }
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(CardCorner)).background(softFill()).animateContentSize(),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { open = !open }
                .rowDivider(visible = facts.isNotEmpty(), start = CardInset, end = 0.dp)
                .padding(start = CardInset, end = CardInset, top = 12.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(
                    DamailIcons.Sparkle,
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.size(17.dp),
                )
                Text(
                    stringResource(R.string.reader_ai_summary),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    color = muted,
                    modifier = Modifier.weight(1f),
                )
                if (reanalyzing) {
                    Text(stringResource(R.string.reader_reanalyzing), fontSize = 13.sp, lineHeight = 18.sp, color = muted)
                    InfiniteProgressIndicator(size = 16.dp, color = muted)
                }
            }
            if (insight.summary.isNotBlank()) {
                Text(
                    insight.summary,
                    fontSize = 15.sp,
                    lineHeight = 21.sp,
                    maxLines = if (open) Int.MAX_VALUE else SUMMARY_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        facts.forEachIndexed { index, fact -> FactRow(fact, divider = index < facts.lastIndex, onCopy) }
    }
}

private val CardInset = 16.dp
private val FactIcon = 24.dp
private val FactGap = 12.dp

@Composable
private fun factsOf(extracted: Extracted): List<Fact> {
    val locale = LocalConfiguration.current.locales[0]
    return buildList {
        extracted.codes.forEach { add(Fact(DamailIcons.Key, stringResource(R.string.reader_codes), it, copy = it, code = true)) }
        extracted.amounts.forEach {
            add(
                Fact(
                    DamailIcons.Payments,
                    it.label?.takeIf(String::isNotBlank) ?: stringResource(R.string.reader_amounts),
                    money(it, locale),
                ),
            )
        }
        extracted.dueDate?.takeIf { it.isNotBlank() }?.let { add(Fact(DamailIcons.Calendar, stringResource(R.string.reader_due), it)) }
        extracted.trackingNumbers.forEach { add(Fact(DamailIcons.Shipping, stringResource(R.string.reader_tracking), it, copy = it)) }
        extracted.actionItems.forEach { add(Fact(DamailIcons.Circle, stringResource(R.string.reader_todo), it)) }
    }
}

/** Icon, what it is and its value, and "Copy" where that helps; the whole row copies. */
@Composable
private fun FactRow(fact: Fact, divider: Boolean, onCopy: (String) -> Unit) {
    val colors = MiuixTheme.colorScheme
    val copy = fact.copy
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (copy != null) Modifier.clickable(role = Role.Button) { onCopy(copy) } else Modifier)
            .rowDivider(visible = divider, start = CardInset + FactIcon + FactGap, end = 0.dp)
            .heightIn(min = 52.dp)
            .padding(horizontal = CardInset, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FactGap),
    ) {
        Icon(fact.icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(FactIcon))
        Column(Modifier.weight(1f)) {
            Text(fact.label, fontSize = 13.sp, lineHeight = 17.sp, color = colors.onSurfaceVariantSummary)
            Text(
                fact.text,
                fontSize = if (fact.code) 20.sp else 15.sp,
                lineHeight = if (fact.code) 26.sp else 20.sp,
                fontWeight = if (fact.code) FontWeight.SemiBold else FontWeight.Normal,
                fontFamily = if (fact.code) FontFamily.Monospace else null,
                letterSpacing = if (fact.code) 1.5.sp else 0.sp,
            )
        }
        if (copy != null) Text(stringResource(UiR.string.common_copy), fontSize = 15.sp, color = colors.primary)
    }
}

@Composable
internal fun categoryName(key: String): String = when (key) {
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
internal fun money(amount: Amount, locale: Locale): String = runCatching {
    NumberFormat.getCurrencyInstance(locale).apply { currency = Currency.getInstance(amount.currency.uppercase()) }.format(amount.value)
}.getOrElse {
    "${amount.currency} ${NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 2 }.format(amount.value)}"
}
