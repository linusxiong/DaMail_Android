package app.damail.android.feature.home.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState

@Composable
internal fun rememberSnackbarState(): SnackbarHostState = remember { SnackbarHostState() }

/** Page body with a snackbar host above its bottom padding (PageScaffold has no snackbar slot of its own). */
@Composable
internal fun WithSnackbar(state: SnackbarHostState, padding: PaddingValues, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        content()
        SnackbarHost(
            state,
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = padding.calculateBottomPadding()),
        )
    }
}
