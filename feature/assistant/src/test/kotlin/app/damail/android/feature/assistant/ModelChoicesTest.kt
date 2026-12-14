package app.damail.android.feature.assistant

import app.damail.android.core.model.AssistantChannel
import app.damail.android.core.model.AssistantEffort
import app.damail.android.core.model.AssistantModelDefault
import app.damail.android.core.model.AssistantModels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelChoicesTest {
    private val anthropic = AssistantChannel("c1", "Main", "anthropic", listOf("model-a", "model-b"))
    private val compat = AssistantChannel("c2", "Compat", "openai", listOf("model-c"))

    private fun choices(
        vararg channels: AssistantChannel,
        default: AssistantModelDefault = AssistantModelDefault("c1", "model-a", "anthropic"),
    ) = ModelChoices(AssistantModels(channels.toList(), default))

    @Test
    fun `no configured models means nothing to pick`() {
        val c = choices(default = AssistantModelDefault(null, "claude-x", "anthropic"))
        assertFalse(c.hasModelChoice)
        assertFalse(c.hasEffortChoice)
    }

    @Test
    fun `a single model that is the default is no choice, but effort still is`() {
        val c = choices(AssistantChannel("c1", "Main", "anthropic", listOf("model-a")))
        assertFalse(c.hasModelChoice)
        assertTrue(c.hasEffortChoice)
    }

    @Test
    fun `a single model that is not the default is a choice`() {
        val c = choices(AssistantChannel("c1", "Main", "anthropic", listOf("other")))
        assertTrue(c.hasModelChoice)
    }

    @Test
    fun `several models and channels are a choice`() {
        val c = choices(anthropic, compat)
        assertTrue(c.hasModelChoice)
        assertTrue(c.hasMultipleChannels)
        assertEquals(3, c.options.size)
    }

    @Test
    fun `an unset selection resolves to the server default`() {
        val r = choices(anthropic).resolve(ModelSelection())
        assertNull(r.option)
        assertNull(r.effort)
        assertEquals("anthropic", r.provider)
    }

    @Test
    fun `a valid pick resolves to its option and provider`() {
        val r = choices(anthropic, compat).resolve(ModelSelection("c2", "model-c", AssistantEffort.High))
        assertEquals(ModelOption("c2", "Compat", "model-c", "openai"), r.option)
        assertEquals("openai", r.provider)
        assertEquals(AssistantEffort.High, r.effort)
    }

    @Test
    fun `a pick whose model was removed falls back to the default`() {
        val r = choices(anthropic).resolve(ModelSelection("c1", "gone"))
        assertNull(r.option)
        assertEquals("anthropic", r.provider)
    }

    @Test
    fun `openai compatible channels only accept three effort levels`() {
        val c = choices(anthropic, compat)
        assertEquals(AssistantEffort.entries, c.efforts("anthropic"))
        assertEquals(listOf(AssistantEffort.Low, AssistantEffort.Medium, AssistantEffort.High), c.efforts("openai"))
        assertEquals(c.efforts("openai"), c.efforts("openai-responses"))
        // An effort the picked channel does not accept is dropped instead of being sent.
        assertNull(c.resolve(ModelSelection("c2", "model-c", AssistantEffort.Max)).effort)
        assertEquals(AssistantEffort.Max, c.resolve(ModelSelection("c1", "model-a", AssistantEffort.Max)).effort)
    }
}
