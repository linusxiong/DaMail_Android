package app.damail.android.core.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.damail.android.core.ui.R
import app.damail.android.core.ui.component.glass.blurredBarBackground
import app.damail.android.core.ui.component.glass.rememberGlassBackdrop
import app.damail.android.core.ui.theme.DamailIcons
import com.kyant.backdrop.backdrops.layerBackdrop
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Opacity of the top bar color over the blurred content (the rest is the blur showing through). */
private const val GLASS_BAR_ALPHA = 0.72f

/**
 * Standard page: miuix top bar (large collapsing title by default), optional back button, and a
 * content slot that receives the padding to apply. Scrollable content inside collapses the title
 * automatically (nested scroll is wired on the container, only when the large bar is rendered:
 * a connection without a bar to drive consumes every upward drag).
 *
 * Tab roots pass [bottomInset], the space the floating tab bar occupies at the bottom (bar height,
 * gap and navigation bar inset), and `onBack = null`.
 *
 * With blur on (Appearance), the top bar is translucent over a blurred recording of the content.
 * The content is laid out under the bar, so a scrolling list passed the padding as `contentPadding`
 * scrolls beneath it; content padded with `Modifier.padding` simply shows the page color there.
 * [blurBar] = false keeps the bar opaque and records nothing. It is **required** for any page that
 * contains a WebView: the recording draws the content into an offscreen layer, and a WebView drawn
 * there crashes natively in hwui (`GLFunctorDrawable::onDraw`, seen on Android 13).
 */
@Composable
fun PageScaffold(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    largeTitle: Boolean = true,
    bottomInset: Dp = 0.dp,
    blurBar: Boolean = true,
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val backdrop = if (blurBar) rememberGlassBackdrop() else null
    val surface = MiuixTheme.colorScheme.surface
    val barColor = if (backdrop != null) surface.copy(alpha = GLASS_BAR_ALPHA) else surface
    val barModifier = remember(backdrop) { if (backdrop != null) Modifier.blurredBarBackground(backdrop) else Modifier }
    // A page may supply its own leading icon (the mail tab's drawer button); otherwise Back when there is one.
    val leadingIcon: @Composable () -> Unit = navigationIcon ?: {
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
                    modifier = barModifier,
                    color = barColor,
                    subtitle = subtitle,
                    navigationIcon = leadingIcon,
                    actions = actions,
                    scrollBehavior = scrollBehavior,
                )
            } else {
                SmallTopAppBar(
                    title = title,
                    modifier = barModifier,
                    color = barColor,
                    subtitle = subtitle,
                    navigationIcon = leadingIcon,
                    actions = actions,
                )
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
                // bottomInset already includes the navigation bar inset; do not count it twice.
                bottom = maxOf(inner.calculateBottomPadding(), bottomInset),
            )
        Box(
            Modifier
                .fillMaxSize()
                .then(if (largeTitle) Modifier.nestedScroll(scrollBehavior.nestedScrollConnection) else Modifier)
                // The empty graphicsLayer gives the content its own render node: layerBackdrop draws its content
                // twice (to the screen and into the recording), and with a layer in between each of those is a
                // cheap reference instead of running the content's draw code again.
                .then(if (backdrop != null) Modifier.layerBackdrop(backdrop).graphicsLayer { } else Modifier),
        ) {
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
