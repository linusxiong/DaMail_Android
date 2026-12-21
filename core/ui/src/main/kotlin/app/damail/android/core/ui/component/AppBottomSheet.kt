package app.damail.android.core.ui.component

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import app.damail.android.core.ui.theme.LocalDarkTheme
import app.damail.android.core.ui.theme.LocalGroupColor
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Every bottom sheet in the app. miuix's [OverlayBottomSheet] draws to the bottom edge of the screen with no bottom
 * margin and only pads for the keyboard, so the last row ends up under the gesture handle or the navigation buttons.
 * This adds what miuix's own example adds: the navigation (and caption) bar height after the content, plus a small gap.
 * While the keyboard is up the sheet already sits above it, so that part of the space is not added twice.
 */
@Composable
fun AppBottomSheet(
    show: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    startAction: @Composable (() -> Unit)? = null,
    endAction: @Composable (() -> Unit)? = null,
    onDismissFinished: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    OverlayBottomSheet(
        show = show,
        modifier = modifier,
        title = title,
        startAction = startAction,
        endAction = endAction,
        // iOS sheets: the grouped page color with raised cards on it.
        backgroundColor = if (LocalDarkTheme.current) colors.surfaceContainer else colors.surface,
        cornerRadius = 34.dp,
        insideMargin = DpSize(0.dp, 0.dp),
        onDismissRequest = onDismissRequest,
        onDismissFinished = onDismissFinished,
    ) {
        CompositionLocalProvider(
            LocalGroupColor provides if (LocalDarkTheme.current) colors.surfaceContainerHigh else colors.surfaceContainer,
        ) {
            content()
        }
        SheetBottomSpace()
    }
}

/** The space under a sheet's last row: bottom system bars (minus the keyboard) and [SheetBottomGap]. */
@Composable
private fun SheetBottomSpace() {
    Spacer(Modifier.height(SheetBottomGap))
    Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars.union(WindowInsets.captionBar).exclude(WindowInsets.ime)))
}

/** Keeps the last row's touch feedback clear of the gesture handle. */
val SheetBottomGap = 8.dp
