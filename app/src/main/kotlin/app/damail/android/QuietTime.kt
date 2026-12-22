package app.damail.android

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.update

/**
 * Tells when nobody is touching the screen, for work that costs a frame or two and that nobody waits for: composing pages ahead.
 * In a moment without touch nothing moves, and a late frame does not show.
 */
internal class QuietTime(private val millis: Long = QUIET_MILLIS) {
    private data class Touch(val events: Int = 0, val down: Boolean = false)

    private val last = MutableStateFlow(Touch())

    /** Goes on the container of all pages. Only watches: nothing is consumed. */
    val modifier: Modifier =
        Modifier.pointerInput(this) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    touched(down = event.changes.any { it.pressed })
                }
            }
        }

    fun touched(down: Boolean) = last.update { Touch(it.events + 1, down) }

    /** Returns when the screen has not been touched for a whole pause, counted from now at the earliest. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    suspend fun await() {
        last
            .mapLatest {
                if (!it.down) delay(millis)
                !it.down
            }.first { it }
    }

    private companion object {
        /** Longer than a page slide, and than most of a fling. */
        const val QUIET_MILLIS = 1000L
    }
}
