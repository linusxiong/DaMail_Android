package app.damail.android.feature.settings.notifications

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class PushEventHandlerTest {
    private class Endpoints : PushEndpoints {
        val calls = ArrayList<String>()

        override suspend fun onNewEndpoint(endpoint: String, p256dh: String?, auth: String?) {
            calls += "endpoint $endpoint $p256dh $auth"
        }

        override suspend fun onUnregistered() {
            calls += "unregistered"
        }
    }

    private val endpoints = Endpoints()
    private var checks = 0
    private val shown = ArrayList<Pair<String, String>>()
    private var active = true

    private fun TestScope.handler() = PushEventHandler(
        endpoints = { endpoints },
        trigger = { checks++ },
        notifier = { title, body -> shown += title to body },
        active = { active },
        scope = this,
    )

    private fun PushEvents.send(json: String, decrypted: Boolean = true) = onMessage(json.toByteArray(), decrypted)

    @Test
    fun `new mail runs the check at once and shows nothing itself`() = runTest {
        val h = handler()
        h.send("""{"event":"message.received","title":"Alice","body":"Hi"}""")
        // No scheduler hop and no dispatcher: the distributor keeps the app awake for only a few seconds.
        assertEquals(1, checks)
        advanceUntilIdle()
        assertEquals(emptyList<Pair<String, String>>(), shown)
    }

    @Test
    fun `important mail also runs the check`() = runTest {
        handler().send("""{"event":"message.important"}""")
        assertEquals(1, checks)
    }

    @Test
    fun `other events are shown while signed in with notifications on`() = runTest {
        val h = handler()
        h.send("""{"event":"test","title":"DaMail","body":"It works"}""")
        advanceUntilIdle()
        assertEquals(listOf("DaMail" to "It works"), shown)
        assertEquals(0, checks)
    }

    @Test
    fun `other events are dropped when signed out or switched off`() = runTest {
        active = false
        handler().send("""{"event":"test","title":"DaMail","body":"It works"}""")
        advanceUntilIdle()
        assertEquals(emptyList<Pair<String, String>>(), shown)
    }

    @Test
    fun `garbage and undecrypted messages do nothing`() = runTest {
        val h = handler()
        h.send("hello")
        h.send("""{"event":"message.received"}""", decrypted = false)
        h.send("""{"event":"test","title":"x"}""", decrypted = false)
        advanceUntilIdle()
        assertEquals(0, checks)
        assertEquals(emptyList<Pair<String, String>>(), shown)
    }

    @Test
    fun `endpoint and unregistration events go to the registration`() = runTest {
        val h = handler()
        h.onNewEndpoint("https://push.example.com/up/one", "P", "A")
        h.onNewEndpoint("https://push.example.com/up/one", null, null)
        h.onUnregistered()
        advanceUntilIdle()
        assertEquals(
            listOf("endpoint https://push.example.com/up/one P A", "endpoint https://push.example.com/up/one null null", "unregistered"),
            endpoints.calls,
        )
    }
}
