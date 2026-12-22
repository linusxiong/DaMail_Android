package app.damail.android.feature.reader.ui

import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout

/**
 * How high the body of a message is while nobody can tell: its HTML is still being prepared, or the WebView has not laid
 * the document out yet and is 0 px high. Taking that at face value makes everything below the body jump up and down
 * again, and costs the page its scroll position when it is built anew (coming back to it, rotation), because a page that
 * is suddenly short scrolls back.
 *
 * It only decides how much room the body takes. The WebView itself is measured exactly as before: any height but
 * Chromium's own upsets it (ADR 0019).
 */
internal class BodyHeight(known: Int = 0) {
    /** The last height the body really had, in pixels; 0 before the first time. Survives with the page's saved state. */
    var known = known
        private set

    /**
     * The room for a body that measures [content] now. 0 means "not laid out yet": as high as it was before, or [reserve]
     * the first time. While it is still loading (not [complete]) it only grows, a half loaded document is no reason to
     * shrink.
     */
    fun resolve(content: Int, complete: Boolean, reserve: Int): Int = when {
        content <= 0 -> if (known > 0) known else reserve

        else -> {
            known = if (complete) content else maxOf(known, content)
            known
        }
    }

    companion object {
        val Saver = Saver<BodyHeight, Int>(save = { it.known }, restore = { BodyHeight(it) })
    }
}

/** Gives the body the room [height] says, whatever it measures itself. [empty], asked after that, is a body not laid out yet. */
internal fun Modifier.holdHeight(height: BodyHeight, complete: Boolean, reserve: Int, empty: () -> Boolean = { false }): Modifier =
    layout { measurable, constraints ->
        val body = measurable.measure(constraints)
        val content = if (empty()) 0 else body.height
        layout(body.width, height.resolve(content, complete, reserve)) { body.place(0, 0) }
    }
