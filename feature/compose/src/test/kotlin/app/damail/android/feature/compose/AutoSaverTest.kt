package app.damail.android.feature.compose

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoSaverTest {
    private class Harness(scope: kotlinx.coroutines.CoroutineScope) {
        var text = ""
        val saved = mutableListOf<String>()
        val states = mutableListOf<SaveState>()
        var failNext: Throwable? = null
        var gate: CompletableDeferred<Unit>? = null
        val saver = AutoSaver(
            scope = scope,
            debounceMs = 1_000,
            snapshot = { text },
            save = { value ->
                gate?.await()
                failNext?.let {
                    failNext = null
                    throw it
                }
                saved += value
            },
            onState = { states += it },
        )

        fun type(value: String) {
            text = value
            saver.markDirty()
        }
    }

    @Test
    fun `saves once after typing stops and sends the newest text`() = runTest {
        val h = Harness(backgroundScope)
        h.type("a")
        advanceTimeBy(600)
        h.type("ab")
        advanceTimeBy(600)
        h.type("abc")
        advanceTimeBy(999)
        assertTrue(h.saved.isEmpty())
        advanceTimeBy(2)
        runCurrent()
        assertEquals(listOf("abc"), h.saved)
        assertEquals(listOf(SaveState.Saving, SaveState.Saved), h.states)
        assertFalse(h.saver.isDirty)
    }

    @Test
    fun `an edit during an in-flight save is saved afterwards and does not cancel it`() = runTest {
        val h = Harness(backgroundScope)
        h.gate = CompletableDeferred()
        h.type("one")
        advanceTimeBy(1_001)
        runCurrent()
        // The first request is on the wire (blocked on the gate); the user keeps typing.
        h.type("two")
        advanceTimeBy(500)
        h.gate!!.complete(Unit)
        advanceTimeBy(600)
        runCurrent()
        assertEquals(listOf("one", "two"), h.saved)
    }

    @Test
    fun `a failed save keeps the draft dirty and the next flush retries it`() = runTest {
        val h = Harness(backgroundScope)
        h.failNext = IllegalStateException("offline")
        h.type("text")
        assertFalse(h.saver.flush())
        assertTrue(h.saver.isDirty)
        assertTrue(h.states.last() is SaveState.Failed)
        assertTrue(h.saver.flush())
        assertEquals(listOf("text"), h.saved)
        assertEquals(SaveState.Saved, h.states.last())
    }

    @Test
    fun `flush saves immediately and a later timer finds nothing to do`() = runTest {
        val h = Harness(backgroundScope)
        h.type("now")
        assertTrue(h.saver.flush())
        assertEquals(listOf("now"), h.saved)
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(listOf("now"), h.saved)
    }

    @Test
    fun `flush without changes does not send anything`() = runTest {
        val h = Harness(backgroundScope)
        assertTrue(h.saver.flush())
        assertTrue(h.saved.isEmpty())
        assertTrue(h.states.isEmpty())
    }

    @Test
    fun `discard forgets pending edits`() = runTest {
        val h = Harness(backgroundScope)
        h.type("gone")
        h.saver.discard()
        advanceTimeBy(5_000)
        runCurrent()
        assertTrue(h.saved.isEmpty())
        assertFalse(h.saver.isDirty)
    }
}
