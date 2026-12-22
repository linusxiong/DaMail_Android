package app.damail.android.feature.reader

import androidx.compose.runtime.saveable.SaverScope
import app.damail.android.feature.reader.security.LinkWarning
import app.damail.android.feature.reader.ui.OverlayState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionSaverTest {
    private val scope = SaverScope { true }

    private fun save(state: OverlayState<Question>): String? = with(QuestionSaver) { scope.save(state) }

    @Test fun `an open question comes back as it was`() {
        val link = LinkWarning("https://example.com/x", null, "example.com", "example.com", listOf("ip"), null, dangerousMail = true)
        listOf(
            Question.Remove(Removal(Removal.Kind.Junk, listOf(1, 2), conversation = true, folderId = 9)),
            Question.Unsubscribe(3),
            Question.RiskyLink(link),
            Question.RemoteImages(4),
        ).forEach { question ->
            val restored = QuestionSaver.restore(save(OverlayState<Question>().apply { show(question) })!!)!!
            assertEquals(question, restored.value)
            assertTrue(restored.visible)
        }
    }

    @Test fun `an answered one does not, nor one this version cannot read`() {
        assertNull(save(OverlayState()))
        assertNull(
            save(
                OverlayState<Question>().apply {
                    show(Question.RemoteImages(4))
                    dismiss()
                },
            ),
        )
        assertNull(QuestionSaver.restore("""{"type":"gone"}"""))
    }
}
