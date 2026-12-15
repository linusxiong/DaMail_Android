package app.damail.android.core.ui.component

import androidx.compose.animation.core.animate
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.damail.android.core.ui.R
import app.damail.android.core.ui.component.glass.GradientBar
import app.damail.android.core.ui.component.glass.rememberGlassBackdrop
import app.damail.android.core.ui.navigation.LocalTabReselect
import app.damail.android.core.ui.theme.DamailIcons
import com.kyant.backdrop.backdrops.layerBackdrop
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.TopAppBar

/**
 * Standard page: miuix top bar (large collapsing title by default), optional back button, and a
 * content slot that receives the padding to apply. Scrollable content inside collapses the title
 * automatically (nested scroll is wired on the container, only when the large bar is rendered:
 * a connection without a bar to drive consumes every upward drag).
 *
 * Tab roots pass [bottomInset], the space the floating tab bar occupies at the bottom (bar height,
 * gap and navigation bar inset), and `onBack = null`.
 *
 * The top bar has no background of its own: it sits on a progressive gradient (KernelSU's look). With
 * blur on (Appearance), the strongest blur and page tint are at the top edge and both fade to nothing
 * at the bottom of the bar, so scrolling content dissolves into it without a visible edge. The
 * content is laid out under the bar, so a scrolling list passed the padding as `contentPadding`
 * scrolls beneath it; content padded with `Modifier.padding` simply shows the page color there.
 * [blurBar] = false (or blur off) keeps the gradient but as page color only, and records nothing. It
 * is **required** for any page that contains a WebView: the recording draws the content into an
 * offscreen layer, and a WebView drawn there crashes natively in hwui (`GLFunctorDrawable::onDraw`,
 * seen on Android 13).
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
    if (largeTitle) {
        // A re-tap on this page's tab (tab roots only) scrolls the list to the top; the collapsed
        // title follows it back open, which a programmatic scroll would not do through nested scroll.
        val reselect = LocalTabReselect.current
        LaunchedEffect(reselect, scrollBehavior) {
            reselect.collect {
                val state = scrollBehavior.state
                animate(initialValue = state.heightOffset, targetValue = 0f) { value, _ -> state.heightOffset = value }
                state.contentOffset = 0f
            }
        }
    }
    val backdrop = if (blurBar) rememberGlassBackdrop() else null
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
            GradientBar(backdrop) {
                if (largeTitle) {
                    TopAppBar(
                        title = title,
                        color = Color.Transparent,
                        subtitle = subtitle,
                        navigationIcon = leadingIcon,
                        actions = actions,
                        scrollBehavior = scrollBehavior,
                    )
                } else {
                    SmallTopAppBar(
                        title = title,
                        // A subtitle sits in the lower part of the band, where the fade lets the content show through
                        // behind the text (model line over a scrolled answer); extra space moves the fade below it.
                        modifier = if (subtitle.isNotEmpty()) Modifier.padding(bottom = SubtitleFadeSpace) else Modifier,
                        color = Color.Transparent,
                        subtitle = subtitle,
                        navigationIcon = leadingIcon,
                        actions = actions,
                    )
                }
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

/** Space under a small bar's subtitle, so the band's fade (the last ~30% of its height) is below the text. */
private val SubtitleFadeSpace = 14.dp

/** Placeholder used by feature stubs until the screen is implemented. */
@Composable
fun PlaceholderPage(title: String, onBack: (() -> Unit)?, bottomInset: Dp = 0.dp) {
    PageScaffold(title = title, onBack = onBack, bottomInset = bottomInset) { padding ->
        EmptyState(stringResource(R.string.common_empty), Modifier.padding(padding))
    }
}
