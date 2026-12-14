package app.damail.android.feature.assistant

import app.damail.android.core.model.ASSISTANT_STOPPED
import app.damail.android.core.model.AssistantEvent
import app.damail.android.core.model.AssistantMessage
import app.damail.android.core.model.AssistantRole
import app.damail.android.core.model.AssistantStep
import app.damail.android.core.model.AssistantStepStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * One row of the chat list: the persisted [message] shape plus what only exists locally.
 * [key] is the list position at creation, which stays unique because the list only ever grows at
 * the end or is cut back at the end, and stays stable when the cached history is replaced by the
 * server's identical copy (no list churn).
 */
data class ChatMessage(
    val key: Long,
    val message: AssistantMessage,
    val streaming: Boolean = false,
    /** The request or connection failed on this device (not reported by the server inside the stream). */
    val failure: Throwable? = null,
) {
    val isUser: Boolean get() = message.role == AssistantRole.User

    /** The answer ended because the user stopped it (an expected outcome, not a failure). */
    val stopped: Boolean get() = message.error == ASSISTANT_STOPPED

    /** Server-reported failure text, or null. */
    val serverError: String? get() = message.error?.takeIf { it != ASSISTANT_STOPPED && it.isNotBlank() }
}

/** Applies one stream event to the answer being built. Events that do not concern the answer return the same instance. */
internal fun ChatMessage.apply(event: AssistantEvent): ChatMessage = when (event) {
    is AssistantEvent.Model -> copy(message = message.copy(model = event.model, channelName = event.channelName))

    is AssistantEvent.Text -> copy(message = message.copy(content = message.content + event.delta))

    is AssistantEvent.ToolStart ->
        copy(message = message.copy(steps = message.steps + AssistantStep(event.id, event.label, AssistantStepStatus.Running)))

    is AssistantEvent.ToolDone ->
        copy(
            message =
            message.copy(
                steps =
                message.steps.map {
                    if (it.id != event.id) {
                        it
                    } else {
                        it.copy(
                            status = if (event.ok) AssistantStepStatus.Ok else AssistantStepStatus.Error,
                            summary = event.summary,
                            draftId = event.draftId,
                        )
                    }
                },
            ),
        )

    is AssistantEvent.Usage -> copy(message = message.copy(usage = event.usage))

    is AssistantEvent.Error -> copy(message = message.copy(error = event.message.ifBlank { null }))

    // Thinking text is not shown; conversation, title and done concern the conversation, not the answer.
    is AssistantEvent.Thinking, is AssistantEvent.Conversation, is AssistantEvent.Title, AssistantEvent.Done -> this
}

/**
 * Closes the answer (done, failed or stopped): trims the text and turns tool calls that never finished
 * into stopped ones. An answer with nothing at all that the user stopped is marked with
 * [ASSISTANT_STOPPED], exactly what the server persists, so reloading shows the same.
 */
internal fun ChatMessage.finish(stopped: Boolean, failure: Throwable? = null): ChatMessage {
    val steps =
        message.steps.map {
            if (it.status == AssistantStepStatus.Running) it.copy(status = AssistantStepStatus.Error, summary = ASSISTANT_STOPPED) else it
        }
    val content = message.content.trim()
    val error =
        when {
            message.error != null -> message.error
            stopped && content.isEmpty() && steps.isEmpty() -> ASSISTANT_STOPPED
            else -> null
        }
    return copy(
        message = message.copy(content = content, steps = steps, error = error),
        streaming = false,
        failure = failure,
    )
}

/**
 * Coalesces text deltas that arrive within [windowMillis] of each other into one event, so the UI
 * re-renders (and re-parses markdown) a few times per second instead of once per token. Order is
 * kept: any other event flushes the pending text first, and the tail is flushed before the stream
 * completes or fails. [windowMillis] <= 0 disables batching.
 */
internal fun Flow<AssistantEvent>.batchText(windowMillis: Long): Flow<AssistantEvent> {
    if (windowMillis <= 0) return this
    val upstream = this
    return channelFlow {
        val lock = Mutex()
        val pending = StringBuilder()
        var scheduled = false
        var flusher: Job? = null

        suspend fun flushLocked() {
            if (pending.isEmpty()) return
            val text = pending.toString()
            pending.setLength(0)
            send(AssistantEvent.Text(text))
        }
        val error: Throwable? =
            try {
                upstream.collect { event ->
                    if (event is AssistantEvent.Text) {
                        lock.withLock {
                            pending.append(event.delta)
                            if (!scheduled) {
                                scheduled = true
                                flusher =
                                    launch {
                                        delay(windowMillis)
                                        lock.withLock {
                                            scheduled = false
                                            flushLocked()
                                        }
                                    }
                            }
                        }
                    } else {
                        lock.withLock {
                            flushLocked()
                            send(event)
                        }
                    }
                }
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                e
            }
        flusher?.cancel()
        lock.withLock { flushLocked() }
        if (error != null) throw error
    }
}
