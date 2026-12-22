package app.damail.android.feature.reader.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * A dialog or sheet that can animate away: the [value] it is about stays while [visible] turns false, because an overlay
 * that leaves the composition vanishes at once. [generation] is new for every [show], so each one starts fresh.
 */
@Stable
internal class OverlayState<T : Any> {
    var value by mutableStateOf<T?>(null)
        private set
    var visible by mutableStateOf(false)
        private set
    var generation by mutableIntStateOf(0)
        private set

    fun show(value: T) {
        this.value = value
        generation++
        visible = true
    }

    fun dismiss() {
        visible = false
    }
}
