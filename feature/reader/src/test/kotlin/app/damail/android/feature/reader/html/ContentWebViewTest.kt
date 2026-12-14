package app.damail.android.feature.reader.html

import android.content.Context
import android.graphics.Canvas
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * A document of a given height, standing in for Chromium's content size and its own measure (a real
 * renderer needs a device): [measureLikeChromium] sets the size Chromium would have chosen.
 */
private class FakeDocumentWebView(context: Context, var range: Int) : ContentWebView(context) {
    var layoutRequests = 0

    init {
        // Chromium's WebView draws itself; the stand-in under Robolectric does not unset this on its own.
        setWillNotDraw(false)
    }

    override fun contentRange(): Int = range

    fun measureLikeChromium(height: Int = range) = setMeasuredDimension(1080, height)

    override fun requestLayout() {
        layoutRequests++
        super.requestLayout()
    }
}

/**
 * The regression behind "I can't scroll the mail": a WebView that is shorter than its document keeps a
 * scroll range of its own and eats the vertical drag. It must follow the document when it grows, for
 * instance after images loaded, and must not chase rounding differences.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ContentWebViewTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun settled(range: Int): FakeDocumentWebView {
        val view = FakeDocumentWebView(context, range)
        view.measureLikeChromium()
        view.layoutRequests = 0
        return view
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun `a document that grew after layout asks for another measure on the next draw`() {
        val view = settled(range = 3_000)

        view.range = 3_071 // an image arrived: 71 px taller
        view.draw(Canvas())
        idle()

        assertEquals(1, view.layoutRequests)
    }

    @Test
    fun `a settled document does not keep asking for layouts`() {
        val view = settled(range = 3_000)

        repeat(5) { view.draw(Canvas()) }
        idle()

        assertEquals(0, view.layoutRequests)
    }

    @Test
    fun `a rounding difference is not a change`() {
        val view = settled(range = 38_335)

        view.range = 38_335 + ContentHeight.TOLERANCE_PX
        repeat(3) { view.draw(Canvas()) }
        idle()

        assertEquals(0, view.layoutRequests)
    }

    @Test
    fun `a document that never settles is asked about once per height`() {
        val view = settled(range = 3_000)

        view.range = 3_500
        repeat(5) { view.draw(Canvas()) }
        idle()

        assertEquals(1, view.layoutRequests)
    }

    @Test
    fun `after the new measure the view is settled again`() {
        val view = settled(range = 3_000)
        view.range = 3_071
        view.draw(Canvas())
        idle()

        view.measureLikeChromium()
        view.layoutRequests = 0
        view.draw(Canvas())
        idle()

        assertEquals(0, view.layoutRequests)
    }

    @Test
    fun `height rules`() {
        val tolerance = ContentHeight.TOLERANCE_PX
        assertEquals(500, ContentHeight.cap(500))
        assertEquals(0, ContentHeight.cap(-3))
        assertEquals(ContentHeight.MAX_PX, ContentHeight.cap(Int.MAX_VALUE))
        assertFalse(ContentHeight.isStale(500, 500))
        assertFalse(ContentHeight.isStale(500 + tolerance, 500))
        assertTrue(ContentHeight.isStale(500 + tolerance + 1, 500))
        assertTrue(ContentHeight.isStale(500 - tolerance - 1, 500))
        assertFalse(ContentHeight.isStale(ContentHeight.MAX_PX + 10, ContentHeight.MAX_PX))
    }
}
