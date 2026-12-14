package app.damail.android.feature.compose

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean

internal sealed interface SaveState {
    data object Idle : SaveState

    data object Saving : SaveState

    data object Saved : SaveState

    data class Failed(val cause: Throwable) : SaveState
}

/**
 * Debounced, serialized saving of one draft.
 *
 * - [markDirty] after every edit restarts the debounce timer; nothing is sent while the user keeps typing.
 * - Saves never overlap ([mutex]) and the payload is read by [snapshot] right before sending, so the
 *   request always carries the newest text even when edits arrived while an earlier save was in flight.
 * - A failed or cancelled save leaves the draft dirty, so the next [flush] (leaving the screen, sending,
 *   going to the background) tries again and no text is lost.
 *
 * The scope should outlive the screen (the app scope) so that "save on leave" is not cancelled with it.
 */
internal class AutoSaver<T>(
    private val scope: CoroutineScope,
    private val debounceMs: Long,
    private val snapshot: suspend () -> T,
    private val save: suspend (T) -> Unit,
    private val onState: (SaveState) -> Unit,
) {
    private val mutex = Mutex()
    private val dirty = AtomicBoolean(false)

    @Volatile private var timer: Job? = null

    val isDirty: Boolean get() = dirty.get()

    fun markDirty() {
        dirty.set(true)
        timer?.cancel()
        timer = scope.launch {
            delay(debounceMs)
            // A sibling job, not a child: the next edit restarts the timer but must not cancel a save that is already on the wire.
            scope.launch { run() }
        }
    }

    /** Saves now if anything changed. True when nothing is left unsaved. */
    suspend fun flush(): Boolean {
        timer?.cancel()
        return run()
    }

    /** Drops pending edits, for when the draft is about to be deleted. */
    fun discard() {
        timer?.cancel()
        dirty.set(false)
    }

    private suspend fun run(): Boolean = mutex.withLock {
        var saved = false
        while (dirty.getAndSet(false)) {
            onState(SaveState.Saving)
            try {
                save(snapshot())
                saved = true
            } catch (e: CancellationException) {
                dirty.set(true)
                throw e
            } catch (e: Throwable) {
                dirty.set(true)
                onState(SaveState.Failed(e))
                return@withLock false
            }
        }
        if (saved) onState(SaveState.Saved)
        true
    }
}
