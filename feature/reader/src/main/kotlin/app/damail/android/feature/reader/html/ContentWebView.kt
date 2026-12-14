package app.damail.android.feature.reader.html

import android.content.Context
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import kotlin.math.roundToInt

/**
 * A WebView that is exactly as tall as its document, so the enclosing Compose scroller moves the whole
 * page and the view never scrolls on its own (ADR 0017).
 *
 * In an unbounded parent Chromium sizes a wrap-content WebView from the document, but it does not always
 * measure again when the document grows afterwards (an image finished decoding, the user pinched). The
 * view then ends up a few pixels short, gains an inner scroll range and swallows the first part of every
 * vertical drag. So the height is re-checked whenever the view is drawn, which happens after any content
 * change, and another measure is requested when it no longer matches.
 *
 * The measured size itself is Chromium's own and must stay so: giving the view any other height (even one
 * pixel) makes it leave wrap-content mode, lay the page out against the new height and report a taller
 * document, which grows the view again without end.
 */
internal open class ContentWebView(context: Context) : WebView(context) {
    private var requestedRange = NONE

    /**
     * The document's height in pixels at the current zoom. [WebView.getScale] is deprecated for tracking
     * zoom through callbacks, but it is the value Chromium multiplies the content height with, which is
     * what this compares against (computeVerticalScrollRange grew with every resize in testing).
     */
    @Suppress("DEPRECATION")
    protected open fun contentRange(): Int = (contentHeight * scale).roundToInt()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val capped = ContentHeight.cap(measuredHeight)
        if (capped != measuredHeight) setMeasuredDimension(measuredWidth, capped)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val range = contentRange()
        // Once per distinct document height: a document that never settles must not loop measure and draw.
        if (range != requestedRange && ContentHeight.isStale(range, measuredHeight)) {
            requestedRange = range
            main.post { requestLayout() }
        }
    }

    private companion object {
        const val NONE = -1

        /** Not View.post: that holds the runnable back until the view is attached, and a draw means it is. */
        val main = Handler(Looper.getMainLooper())
    }
}
