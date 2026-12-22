package app.damail.android.feature.reader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.ui.component.ErrorState
import app.damail.android.core.ui.component.LoadingState
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.component.PageStyle
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.userMessage
import app.damail.android.feature.reader.data.attachmentRepository
import app.damail.android.feature.reader.share.ShareFiles
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text

/** The original message (headers and all) as selectable monospace text, with share and save of the `.eml`. */
@Composable
fun MessageSourceScreen(messageId: Long) {
    val vm = graphViewModel(key = "source:$messageId") { MessageSourceViewModel(it.attachmentRepository(), messageId) }
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val noApp = stringResource(R.string.reader_no_app)
    val chooser = stringResource(R.string.reader_share_via)

    val notice = state.notice
    val noticeText = notice?.res?.let { stringResource(it) }
    LaunchedEffect(notice?.seq) {
        if (notice != null && noticeText != null) {
            vm.consumeNotice(notice.seq)
            snackbar.showSnackbar(noticeText)
        }
    }
    val action = state.fileAction
    LaunchedEffect(action?.seq) {
        if (action != null) {
            val ok = ShareFiles.share(context, action.file, ShareFiles.mimeType(action.file.name, action.declaredType), chooser)
            vm.consumeFileAction(action.seq)
            if (!ok) snackbar.showSnackbar(noApp)
        }
    }

    PageScaffold(
        title = stringResource(R.string.reader_source),
        onBack = rememberPop(),
        largeTitle = false,
        style = PageStyle.Plain,
        actions = {
            val ready = !state.loading && state.error == null
            IconButton(onClick = vm::share, enabled = ready) {
                Icon(DamailIcons.Share, contentDescription = stringResource(R.string.reader_share))
            }
            IconButton(onClick = vm::save, enabled = ready) {
                Icon(DamailIcons.Download, contentDescription = stringResource(R.string.reader_source_save))
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            when {
                state.loading -> LoadingState(Modifier.padding(padding))

                state.error != null -> ErrorState(
                    state.error?.userMessage().orEmpty(),
                    onRetry = vm::load,
                    modifier = Modifier.padding(padding),
                )

                else ->
                    SelectionContainer {
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = padding.calculateTopPadding(),
                                bottom =
                                padding.calculateBottomPadding() + 16.dp,
                            ),
                        ) {
                            itemsIndexed(state.lines, key = { index, _ -> index }, contentType = { _, _ -> "line" }) { _, line ->
                                Text(line.ifEmpty { " " }, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                            }
                            if (state.truncated) {
                                item(key = "more", contentType = "more") {
                                    Text("…", fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                                }
                            }
                        }
                    }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = padding.calculateBottomPadding()))
        }
    }
}
