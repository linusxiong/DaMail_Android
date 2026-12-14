package app.damail.android.feature.mail.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.SemanticItem
import app.damail.android.core.ui.component.EmptyState
import app.damail.android.core.ui.component.ErrorState
import app.damail.android.core.ui.component.LoadingState
import app.damail.android.core.ui.component.SenderAvatar
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.Dates
import app.damail.android.core.ui.util.userMessage
import app.damail.android.feature.mail.R
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Result of the natural-language search: what the model understood, then the matching mail with its reason. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AiResults(state: AiState, contentPadding: PaddingValues, onOpen: (String) -> Unit, onRetry: () -> Unit, onPlain: () -> Unit) {
    when (state) {
        AiState.Off -> Unit

        is AiState.Loading -> LoadingState()

        is AiState.Failed ->
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) { ErrorState(state.error.userMessage(), onRetry) }
                TextButton(
                    text = stringResource(R.string.mail_ai_plain),
                    onClick = onPlain,
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                )
            }

        is AiState.Done -> {
            val result = state.result
            LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
                item(key = "intent", contentType = "intent") {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(
                                DamailIcons.Sparkle,
                                contentDescription = null,
                                tint = MiuixTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(result.intent.ifBlank { state.q }, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        }
                        val tags = remember(result) {
                            result.filters.split(' ').filter { it.isNotBlank() } +
                                result.keywords.map { it.joinToString(" / ") }
                        }
                        if (tags.isNotEmpty()) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                tags.forEach { tag -> Chip(tag) }
                            }
                        }
                    }
                }
                if (result.items.isEmpty()) {
                    item(key = "empty", contentType = "empty") {
                        Box(Modifier.fillParentMaxHeight(0.6f)) { EmptyState(stringResource(R.string.mail_ai_empty)) }
                    }
                } else {
                    items(result.items, key = { it.id }, contentType = { "ai" }) { item -> AiRow(item, onOpen) }
                }
                item(key = "plain", contentType = "action") {
                    TextButton(
                        text = stringResource(R.string.mail_ai_plain),
                        onClick = onPlain,
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AiRow(item: SemanticItem, onOpen: (String) -> Unit) {
    val date = remember(item.date) { Dates.short(item.date) }
    val secondary = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Row(
        Modifier.fillMaxWidth().clickable { onOpen(item.threadId) }.padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SenderAvatar(name = item.fromName, address = item.fromAddress, size = 40.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!item.seen) Box(Modifier.size(8.dp).background(MiuixTheme.colorScheme.primary, CircleShape))
                Text(
                    item.fromName?.takeIf { it.isNotBlank() } ?: item.fromAddress.orEmpty(),
                    modifier = Modifier.weight(1f),
                    fontSize = 16.sp,
                    fontWeight = if (item.seen) FontWeight.Medium else FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.hasAttachments) Icon(DamailIcons.Attach, null, Modifier.size(15.dp), tint = secondary)
                Text(date, fontSize = 12.sp, color = secondary, maxLines = 1)
            }
            Text(
                item.subject.ifBlank { stringResource(R.string.mail_no_subject) },
                fontSize = 15.sp,
                fontWeight = if (item.seen) FontWeight.Normal else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val why = item.reason.ifBlank { item.summary ?: item.snippet }
            if (why.isNotBlank()) Text(why, fontSize = 13.sp, color = secondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Chip(text: String) {
    Text(
        text,
        modifier = Modifier.background(
            MiuixTheme.colorScheme.primary.copy(alpha = 0.12f),
            RoundedCornerShape(4.dp),
        ).padding(horizontal = 6.dp, vertical = 2.dp),
        fontSize = 12.sp,
        color = MiuixTheme.colorScheme.primary,
    )
}
