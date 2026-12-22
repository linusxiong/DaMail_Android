package app.damail.android

import androidx.compose.ui.unit.LayoutDirection
import top.yukonga.miuix.kmp.nav.transition.NavTransition
import top.yukonga.miuix.kmp.nav.transition.navGraphicsTransition
import kotlin.math.roundToInt

/**
 * The look of miuix's page slide (`NavTransitions.MiuixDefault`), with two differences in what the pages below the top one cost:
 *
 * - They stay composed ([KEPT_BELOW] deep). By default only the first one does. The app opens on the inbox above the tabs, so
 *   opening a conversation threw the tabs away, and closing it composed them again in the last frame of the slide (41 ms on a
 *   Pixel 9a), followed by one more slow frame per preloaded tab.
 * - A page that is covered completely is not drawn: no layer, no scrim. By default the one below the top is still drawn aside at
 *   90 % opacity, which takes a full-screen buffer, under a full-screen scrim, all beneath an opaque page.
 */
internal val PageTransition: NavTransition =
    navGraphicsTransition(
        opaqueDepth = KEPT_BELOW,
        scrim = { scope -> scope.relativeDepth.let { if (it >= 1f) 0f else it.coerceAtLeast(0f) } },
    ) { scope ->
        val depth = scope.relativeDepth
        val width = scope.layoutSize.width.toFloat()
        val forward = if (scope.layoutDirection == LayoutDirection.Rtl) -1f else 1f
        when {
            // Coming in or leaving, on top: the full width, on whole pixels (the edge of the clipped corners shimmers between them).
            depth <= 0f -> translationX = (forward * (-depth).coerceAtMost(1f) * width).roundToInt().toFloat()

            // Partly covered: a quarter of the width the other way, slightly faded.
            depth < 1f -> {
                translationX = -forward * depth * width * 0.25f
                alpha = 1f - 0.1f * depth
            }

            else -> alpha = 0f
        }
    }

/** Enough for tabs, mailbox, search and conversation, or tabs, mailbox, conversation and reply, with every page kept. */
private const val KEPT_BELOW = 3f
