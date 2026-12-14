package app.damail.android.feature.home.common

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex

/** Progress of the last network refresh behind a cached screen. [error] is kept until the next attempt. */
internal data class RefreshState(val running: Boolean = false, val error: Throwable? = null)

/**
 * Runs network refreshes one at a time and publishes their progress. A refresh that is requested
 * while another one is running is dropped (the running one already fetches the latest data).
 */
internal class RefreshTracker(initiallyRunning: Boolean = true) {
    private val _state = MutableStateFlow(RefreshState(running = initiallyRunning))
    val state: StateFlow<RefreshState> = _state
    private val mutex = Mutex()

    suspend fun run(block: suspend () -> Unit) {
        if (!mutex.tryLock()) return
        try {
            _state.value = RefreshState(running = true)
            val error =
                try {
                    block()
                    null
                } catch (e: CancellationException) {
                    _state.value = RefreshState()
                    throw e
                } catch (e: Exception) {
                    e
                }
            _state.value = RefreshState(running = false, error = error)
        } finally {
            mutex.unlock()
        }
    }

    /** Forgets a previous error and shows the spinner again, e.g. when the screen switches to other data. */
    fun reset(running: Boolean = true) {
        _state.value = RefreshState(running = running)
    }
}
