package app.damail.android.core.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.damail.android.core.ui.R
import app.damail.android.core.ui.theme.DamailIcons
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.TopAppBar

/**
 * Standard page: miuix top bar (large collapsing title by default), optional back button, and a
 * content slot that receives the padding to apply. Scrollable content inside collapses the title
 * automatically (nested scroll is wired on the container). Tab roots pass [bottomInset] for the
 * navigation bar and `onBack = null`.
 */
@Composable
fun PageScaffold(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    largeTitle: Boolean = true,
    bottomInset: Dp = 0.dp,
    actions: @Composable RowScope.() -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val navigationIcon: @Composable () -> Unit = {
        if (onBack != null) {
            IconButton(onClick = onBack, modifier = Modifier.padding(start = 12.dp)) {
                Icon(DamailIcons.Back, contentDescription = stringResource(R.string.common_back))
            }
        }
    }
    Scaffold(
        modifier = modifier,
        topBar = {
            if (largeTitle) {
                TopAppBar(
                    title = title,
                    subtitle = subtitle,
                    navigationIcon = navigationIcon,
                    actions = actions,
                    scrollBehavior = scrollBehavior,
                )
            } else {
                SmallTopAppBar(title = title, subtitle = subtitle, navigationIcon = navigationIcon, actions = actions)
            }
        },
        bottomBar = bottomBar,
        floatingActionButton = floatingActionButton,
    ) { inner ->
        val direction = LocalLayoutDirection.current
        val padding =
            PaddingValues(
                start = inner.calculateStartPadding(direction),
                top = inner.calculateTopPadding(),
                end = inner.calculateEndPadding(direction),
                bottom = inner.calculateBottomPadding() + bottomInset,
            )
        Box(Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection)) {
            content(padding)
        }
    }
}

/** Placeholder used by feature stubs until the screen is implemented. */
@Composable
fun PlaceholderPage(title: String, onBack: (() -> Unit)?, bottomInset: Dp = 0.dp) {
    PageScaffold(title = title, onBack = onBack, bottomInset = bottomInset) { padding ->
        EmptyState(stringResource(R.string.common_empty), Modifier.padding(padding))
    }
}
