package app.damail.android.feature.mail

import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import java.util.concurrent.ConcurrentHashMap

/**
 * Counts how often composable functions run (a skipped call does not), from the trace markers the Compose compiler
 * leaves in them. Names are those of the source: `ThreadRow`, or `ThreadRow.<anonymous>` for a lambda inside it.
 */
@OptIn(InternalComposeTracingApi::class)
internal class Recompositions : CompositionTracer {
    private val runs = ConcurrentHashMap<String, Int>()

    override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
        runs.merge(info.substringBefore(" ("), 1, Int::plus)
    }

    override fun traceEventEnd() = Unit

    override fun isTraceInProgress() = true

    /** Runs of the function called [name] during the last [during], in whatever package it is. */
    operator fun get(name: String): Int = runs.entries.filter { it.key.endsWith(".$name") }.sumOf { it.value }

    /** Everything that ran, for the message of a failed assertion. */
    override fun toString() = runs.entries.sortedByDescending { it.value }.joinToString("\n") { "${it.value} ${it.key}" }

    fun during(block: () -> Unit): Recompositions {
        runs.clear()
        Composer.setTracer(this)
        try {
            block()
        } finally {
            Composer.setTracer(null)
        }
        return this
    }
}
