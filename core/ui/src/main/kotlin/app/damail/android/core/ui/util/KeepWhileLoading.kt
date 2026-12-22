package app.damail.android.core.ui.util

import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch

/** Longer than most answers take, shorter than anyone waits for without a sign of work. */
private const val KEEP_MILLIS = 400L

/**
 * While a state [isLoading] (another search, order, filter or range was picked), [keep] puts what was on screen before into it, so
 * that the list is replaced in one step instead of blinking through a spinner. After [millis] without an answer the state
 * goes out as it is.
 */
fun <S : Any> Flow<S>.keepWhileLoading(isLoading: (S) -> Boolean, keep: (state: S, before: S) -> S, millis: Long = KEEP_MILLIS): Flow<S> =
    channelFlow {
        var before: S? = null
        var latest: S? = null
        var limit: Job? = null
        collect { state ->
            latest = state
            val old = before
            if (!isLoading(state)) {
                limit?.cancel()
                limit = null
                before = state
                send(state)
            } else if (old == null) {
                send(state)
            } else {
                send(keep(state, old))
                // Measured from the first loading state: picking on does not keep old results on screen for longer.
                if (limit == null) {
                    limit = launch {
                        delay(millis)
                        before = null
                        limit = null
                        send(latest)
                    }
                }
            }
        }
    }
