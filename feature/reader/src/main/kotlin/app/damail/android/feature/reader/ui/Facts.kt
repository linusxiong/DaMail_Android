package app.damail.android.feature.reader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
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
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.reader.R
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale
import app.damail.android.core.ui.R as UiR

/** Corner of the cards between subject and body (security warning). */
internal val CardCorner = 20.dp

/** One thing the analysis pulled out of the mail. [copy]: what a tap puts on the clipboard, null for facts to read. */
private class Fact(val icon: ImageVector, val kind: String, val text: String, val label: String? = null, val copy: String? = null)

/**
 * What the analysis found in the mail, small under the subject: codes, amounts, the due date and tracking numbers as
 * capsules (codes and numbers copy with one tap), things to do as short lines. Nothing when it found nothing.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Facts(extracted: Extracted, onCopy: (String) -> Unit, modifier: Modifier = Modifier) {
    val facts = factsOf(extracted)
    if (facts.isEmpty() && extracted.actionItems.isEmpty()) return
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (facts.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                facts.forEach { FactChip(it, onCopy) }
            }
        }
        extracted.actionItems.forEach { todo ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LineIcon(DamailIcons.Circle, stringResource(R.string.reader_todo))
                Text(todo, fontSize = 15.sp, lineHeight = 21.sp)
            }
        }
    }
}

/** The icon in front of a line of 15 / 21 sp text (summary, thing to do), level with its first line. */
@Composable
internal fun LineIcon(icon: ImageVector, description: String) = Icon(
    icon,
    contentDescription = description,
    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    modifier = Modifier.padding(top = 2.dp).size(17.dp),
)

@Composable
private fun factsOf(extracted: Extracted): List<Fact> {
    val locale = LocalConfiguration.current.locales[0]
    return buildList {
        extracted.codes.forEach { add(Fact(DamailIcons.Key, stringResource(R.string.reader_codes), it, copy = it)) }
        extracted.amounts.forEach {
            add(
                Fact(
                    DamailIcons.Payments,
                    stringResource(R.string.reader_amounts),
                    money(it, locale),
                    label = it.label?.takeIf(String::isNotBlank),
                ),
            )
        }
        extracted.dueDate?.takeIf { it.isNotBlank() }?.let {
            val due = stringResource(R.string.reader_due)
            add(Fact(DamailIcons.Calendar, due, it, label = due))
        }
        extracted.trackingNumbers.forEach { add(Fact(DamailIcons.Shipping, stringResource(R.string.reader_tracking), it, copy = it)) }
    }
}

@Composable
private fun FactChip(fact: Fact, onCopy: (String) -> Unit) {
    val colors = MiuixTheme.colorScheme
    val copy = fact.copy
    Row(
        Modifier
            .clip(CircleShape)
            .background(softFill())
            .then(
                if (copy != null) {
                    Modifier.clickable(role = Role.Button, onClickLabel = stringResource(UiR.string.common_copy)) { onCopy(copy) }
                } else {
                    Modifier
                },
            ).heightIn(min = 40.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(fact.icon, contentDescription = fact.kind, tint = colors.primary, modifier = Modifier.size(18.dp))
        if (fact.label != null) {
            Text(
                fact.label,
                Modifier.weight(1f, fill = false),
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = colors.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            fact.text,
            if (copy != null) Modifier.weight(1f, fill = false) else Modifier,
            fontSize = 15.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = if (copy != null) FontFamily.Monospace else null,
        )
        if (copy !=
            null
        ) {
            Icon(DamailIcons.Copy, contentDescription = null, tint = colors.onSurfaceVariantSummary, modifier = Modifier.size(15.dp))
        }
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
