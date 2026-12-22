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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.SemanticItem
import app.damail.android.core.model.SemanticSearchResult
import app.damail.android.core.ui.component.EmptyState
import app.damail.android.core.ui.component.ErrorState
import app.damail.android.core.ui.component.LoadingState
import app.damail.android.core.ui.component.PageMargin
import app.damail.android.core.ui.component.RowChevron
import app.damail.android.core.ui.component.SenderAvatar
import app.damail.android.core.ui.component.rowDivider
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.Dates
import app.damail.android.core.ui.util.userMessage
import app.damail.android.feature.mail.R
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Unread dot in front of the avatar; the same columns as the rows of a mailbox (docs/spec/ui.md). */
private val StatusStart = 6.dp
private val StatusSlot = 28.dp
private val Avatar = 44.dp
private val AvatarGap = 10.dp

/**
 * Result of the natural-language search: what the model understood, then the matching mail with its reason.
 * [onPlain] runs the same words as a normal search.
 */
@Composable
internal fun AiResults(
    state: AiState,
    contentPadding: PaddingValues,
    onOpen: (String) -> Unit,
    onRetry: () -> Unit,
    onPlain: (String) -> Unit,
) {
    when (state) {
        AiState.Off -> Unit

        is AiState.Loading -> LoadingState(Modifier.padding(contentPadding))

        is AiState.Failed ->
            Column(Modifier.fillMaxSize().padding(contentPadding)) {
                Box(Modifier.weight(1f)) { ErrorState(state.error.userMessage(), onRetry) }
                PlainSearch { onPlain(state.q) }
            }

        is AiState.Done -> {
            val result = state.result
            LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
                item(key = "intent", contentType = "intent") { Intent(result, state.q) }
                if (result.items.isEmpty()) {
                    item(key = "empty", contentType = "empty") {
                        Box(Modifier.fillParentMaxHeight(0.5f)) { EmptyState(stringResource(R.string.mail_ai_empty)) }
                    }
                } else {
                    items(result.items, key = { it.id }, contentType = { "ai" }) { item -> AiRow(item, onOpen) }
                }
                item(key = "plain", contentType = "action") { PlainSearch { onPlain(state.q) } }
            }
        }
    }
}

/** Title, the request as the model read it, and the filters and keywords it searched for. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Intent(result: SemanticSearchResult, q: String) {
    val tags =
        remember(result) { result.filters.split(' ').filter { it.isNotBlank() } + result.keywords.map { it.joinToString(" / ") } }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(top = 16.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(DamailIcons.Sparkle, contentDescription = null, tint = MiuixTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Text(
                stringResource(R.string.mail_ai_search),
                modifier = Modifier.semantics { heading() },
                fontSize = 20.sp,
                lineHeight = 26.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Text(result.intent.ifBlank { q }, fontSize = 15.sp, lineHeight = 21.sp)
        if (tags.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                tags.forEach { Tag(it) }
            }
        }
    }
}

@Composable
private fun Tag(text: String) {
    Text(
        text,
        modifier = Modifier.background(MiuixTheme.colorScheme.secondaryContainer, CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
        fontSize = 13.sp,
        lineHeight = 18.sp,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    )
}

@Composable
private fun PlainSearch(onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(horizontal = PageMargin),
        contentAlignment = Alignment.Center,
    ) {
        Text(stringResource(R.string.mail_ai_plain), fontSize = 17.sp, color = MiuixTheme.colorScheme.primary)
    }
}

/** A row like those of the thread list, with the reason of the match in place of the snippet. */
@Composable
private fun AiRow(item: SemanticItem, onOpen: (String) -> Unit) {
    val date = remember(item.date) { Dates.short(item.date) }
    val secondary = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onOpen(item.threadId) }
            .rowDivider(start = StatusStart + StatusSlot + Avatar + AvatarGap, end = PageMargin)
            .padding(start = StatusStart, end = PageMargin, top = 10.dp, bottom = 10.dp),
    ) {
        Box(Modifier.width(StatusSlot).heightIn(min = Avatar), contentAlignment = Alignment.Center) {
            if (!item.seen) Box(Modifier.size(10.dp).background(MiuixTheme.colorScheme.primary, CircleShape))
        }
        SenderAvatar(name = item.fromName, address = item.fromAddress, size = Avatar)
        Column(Modifier.weight(1f).padding(start = AvatarGap)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    item.fromName?.takeIf { it.isNotBlank() } ?: item.fromAddress.orEmpty(),
                    modifier = Modifier.weight(1f),
                    fontSize = 17.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.hasAttachments) Icon(DamailIcons.Attach, null, Modifier.size(16.dp), tint = secondary)
                Text(date, fontSize = 15.sp, color = secondary, maxLines = 1)
                RowChevron(Modifier.size(16.dp))
            }
            Text(
                item.subject.ifBlank { stringResource(R.string.mail_no_subject) },
                fontSize = 15.sp,
                lineHeight = 20.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val why = item.reason.ifBlank { item.summary ?: item.snippet }
            if (why.isNotBlank()) {
                Text(why, fontSize = 15.sp, lineHeight = 20.sp, color = secondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
