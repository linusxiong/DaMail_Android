package app.damail.android.feature.reader

/** The conversations before and after the open one, in the order of the list it was opened from; null at either end. */
internal data class Neighbours(val previous: String?, val next: String?)

/** Null when [id] is not in [order]: opened from a notification or another page, so there is nothing to step through. */
internal fun neighboursOf(order: List<String>, id: String): Neighbours? {
    val at = order.indexOf(id)
    return if (at < 0) null else Neighbours(order.getOrNull(at - 1), order.getOrNull(at + 1))
}

/**
 * Which way the reader is stepping. Replacing the top route swaps the page without a transition, so the arriving page
 * plays its own; this is how it learns the direction. In memory only: after process death there is nothing to animate.
 */
internal object ThreadStep {
    private var target: String? = null
    private var direction = 0

    /** [direction]: 1 towards the next conversation (its content comes up from below), -1 towards the previous one. */
    fun begin(threadId: String, direction: Int) {
        target = threadId
        this.direction = direction
    }

    /** 0 when [threadId] was opened in any other way. */
    fun directionFor(threadId: String): Int = if (threadId == target) direction else 0

    fun end(threadId: String) {
        if (threadId == target) target = null
    }
}
