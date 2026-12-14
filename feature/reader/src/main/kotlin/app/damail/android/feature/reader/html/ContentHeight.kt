package app.damail.android.feature.reader.html

import kotlin.math.abs

/**
 * Height rules for a mail WebView that is exactly as tall as its document (ADR 0017): the page
 * scrolls as a whole, so the view must never be shorter than its content (that would give it a second,
 * inner scroll range) and must follow the content when it grows (images arrive, the user zooms).
 * Pure functions so the rules are unit tested without a WebView.
 */
internal object ContentHeight {
    /** A sanity cap (about 34 000 dp at 3.5x) so a hostile document cannot ask for an absurd view. */
    const val MAX_PX = 120_000

    /** Chromium reports the document in whole CSS pixels; at 3.5x that is up to 4 px off its own measure. */
    const val TOLERANCE_PX = 8

    /** The height a view may take: what Chromium measured, within the cap. */
    fun cap(height: Int, max: Int = MAX_PX): Int = height.coerceIn(0, max)

    /**
     * True when a view of [height] no longer matches a document of [range] pixels and must be measured again.
     * Within [TOLERANCE_PX] is a match: re-measuring for a rounding difference would never end.
     */
    fun isStale(range: Int, height: Int, max: Int = MAX_PX): Boolean = abs(cap(range, max) - height) > TOLERANCE_PX
}
