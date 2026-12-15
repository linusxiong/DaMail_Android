package app.damail.android.feature.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReplyTargetTest {
    private val messages = listOf(message(1), message(2), message(3))

    @Test fun `the newest open message is the target`() {
        assertEquals(3L, replyTarget(messages, expanded = setOf(1, 3), focusId = null)?.id)
        assertEquals(2L, replyTarget(messages, expanded = setOf(1, 2), focusId = null)?.id)
    }

    @Test fun `an open focused message wins over newer open ones`() {
        assertEquals(1L, replyTarget(messages, expanded = setOf(1, 3), focusId = 1)?.id)
    }

    @Test fun `a focused message that is folded or missing is ignored`() {
        assertEquals(3L, replyTarget(messages, expanded = setOf(3), focusId = 1)?.id)
        assertEquals(3L, replyTarget(messages, expanded = setOf(3), focusId = 99)?.id)
    }

    @Test fun `with everything folded the newest message is the target`() {
        assertEquals(3L, replyTarget(messages, expanded = emptySet(), focusId = null)?.id)
    }

    @Test fun `an empty thread has no target`() {
        assertNull(replyTarget(emptyList(), emptySet(), null))
    }
}
