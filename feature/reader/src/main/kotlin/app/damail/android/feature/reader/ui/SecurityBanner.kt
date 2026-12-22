package app.damail.android.feature.reader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.MessageSecurity
import app.damail.android.core.model.Risk
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.theme.StatusColors
import app.damail.android.feature.reader.R
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Whether [security] deserves a banner: not safe, and not only weak signals (first contact, urgency). */
internal fun MessageSecurity.needsBanner(): Boolean = verdict != Risk.Safe && !(signals.isNotEmpty() && signals.all { it.isWeak() })

/** Phishing warning with the reasons and the SPF/DKIM/DMARC results. */
@Composable
internal fun SecurityBanner(security: MessageSecurity, modifier: Modifier = Modifier) {
    if (!security.needsBanner()) return
    val dangerous = security.verdict == Risk.Dangerous
    val accent = if (dangerous) MiuixTheme.colorScheme.error else StatusColors.warning
    val resources = LocalResources.current
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CardCorner))
            .background(accent.copy(alpha = 0.12f))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(
                if (dangerous) DamailIcons.Warning else DamailIcons.Shield,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(20.dp),
            )
            Text(
                stringResource(if (dangerous) R.string.reader_security_dangerous else R.string.reader_security_suspicious),
                color = accent,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                modifier = Modifier.weight(1f),
            )
            when (security.source) {
                "ai" -> Tag(stringResource(R.string.reader_security_source_ai), accent)
                "hybrid" -> Tag(stringResource(R.string.reader_security_source_hybrid), accent)
            }
        }
        if (security.signals.isEmpty()) {
            Reason(stringResource(R.string.reader_security_no_reasons))
        } else {
            security.signals.forEach { Reason(resources.signalText(it)) }
        }
        security.auth?.let { auth ->
            val checks = listOf("SPF" to auth.spf, "DKIM" to auth.dkim, "DMARC" to auth.dmarc).filter { it.second != null }
            if (checks.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    checks.forEach { (name, result) ->
                        val ok = result.equals("pass", ignoreCase = true)
                        Text(
                            "$name $result",
                            fontSize = 13.sp,
                            color = if (ok) MiuixTheme.colorScheme.onSurfaceVariantSummary else MiuixTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}

/** One reason of a warning, wrapped lines in line with the first. */
@Composable
internal fun Reason(text: String, fontSize: TextUnit = 15.sp) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // By baseline: a line with Chinese text is laid out in a taller font than the dot.
        Text("•", fontSize = fontSize, lineHeight = fontSize * REASON_LINE, modifier = Modifier.alignByBaseline())
        Text(text, fontSize = fontSize, lineHeight = fontSize * REASON_LINE, modifier = Modifier.weight(1f).alignByBaseline())
    }
}

private const val REASON_LINE = 1.35f
