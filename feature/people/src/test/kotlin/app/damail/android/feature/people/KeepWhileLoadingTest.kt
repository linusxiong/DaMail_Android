package app.damail.android.feature.people

import app.damail.android.feature.people.common.keepWhileLoading
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class KeepWhileLoadingTest {
    /** [rows] null: loading. */
    private data class State(val query: String, val rows: String?)

    private val source = MutableStateFlow(State("a", null))
    private val seen = mutableListOf<State>()

    private fun TestScope.collect() {
        backgroundScope.launch {
            source.keepWhileLoading({ it.rows == null }, { state, before -> state.copy(rows = before.rows) }, millis = 400).collect {
                seen +=
                    it
            }
        }
        runCurrent()
    }

    private fun TestScope.emit(state: State, thenWait: Long = 0) {
        source.value = state
        runCurrent()
        advanceTimeBy(thenWait)
        runCurrent()
    }

    @Test
    fun `the first list has nothing to keep`() = runTest {
        collect()
        assertEquals(listOf(State("a", null)), seen)
    }

    @Test
    fun `a quick answer replaces the old rows in one step`() = runTest {
        collect()
        emit(State("a", "1"))
        emit(State("b", null), thenWait = 300)
        emit(State("b", "2"), thenWait = 1_000)
        assertEquals(listOf(State("a", null), State("a", "1"), State("b", "1"), State("b", "2")), seen)
    }

    @Test
    fun `a slow answer shows that it is loading`() = runTest {
        collect()
        emit(State("a", "1"))
        emit(State("b", null), thenWait = 300)
        // Typing on: the wait is not extended.
        emit(State("c", null), thenWait = 200)
        assertEquals(State("c", null), seen.last())
        emit(State("d", null))
        assertEquals(State("d", null), seen.last())
        emit(State("d", "2"))
        assertEquals(State("d", "2"), seen.last())
    }
}
