package app.damail.android.feature.auth

import androidx.lifecycle.SavedStateHandle
import app.damail.android.core.data.session.ServerProbe
import app.damail.android.core.data.session.SetupFlow
import app.damail.android.core.data.session.SignInError
import app.damail.android.core.network.GateInfo
import app.damail.android.core.network.GateProvider
import app.damail.android.core.network.GateReason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OnboardingViewModelTest {
    private val server = "https://mail.example.com/".toHttpUrl()
    private val cloudflare = GateInfo(GateReason.SignInRequired, GateProvider.Cloudflare, "team.example.cloudflareaccess.com")

    private class FakeSetup(var last: Pair<String, String> = "" to "", var lastClientId: String = "") : SetupFlow {
        var probe: (String) -> ServerProbe = { error("probe not expected") }
        var token: (String, String) -> ServerProbe = { _, _ -> error("token not expected") }
        var cookies: (String?) -> ServerProbe = { error("cookies not expected") }
        var signIn: (String, String, String) -> SignInError? = { _, _, _ -> null }
        val probed = mutableListOf<String>()
        val signedIn = mutableListOf<Triple<String, String, String>>()

        override val lastSignIn: Flow<Pair<String, String>> get() = flowOf(last)
        override val lastGateClientId: Flow<String> get() = flowOf(lastClientId)

        override suspend fun probe(server: String): ServerProbe = probe.invoke(server).also { probed += server }

        override suspend fun verifyWithServiceToken(clientId: String, clientSecret: String) = token.invoke(clientId, clientSecret)

        override suspend fun verifyWithGateCookies(cookieHeader: String?) = cookies.invoke(cookieHeader)

        override suspend fun signIn(server: String, username: String, password: String): SignInError? {
            signedIn += Triple(server, username, password)
            return signIn.invoke(server, username, password)
        }

        override fun gateTarget(): HttpUrl? = "https://mail.example.com/".toHttpUrl()
    }

    private val setup = FakeSetup()
    private var needsNotifications = false
    private val asked = mutableListOf<Unit>()

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun vm(saved: SavedStateHandle = SavedStateHandle()) =
        OnboardingViewModel(setup, { needsNotifications }, { asked += Unit }, saved).also { it.begin() }

    @Test
    fun `a first run starts at the welcome step and start goes to the server`() = runTest {
        val vm = vm()
        assertEquals(Step.Welcome, vm.state.value.step)
        vm.start()
        assertEquals(Step.Server, vm.state.value.step)
    }

    @Test
    fun `after a sign-out the wizard starts at the server step with the last server and user filled in`() = runTest {
        setup.last = "https://mail.example.com/" to "alice"
        setup.lastClientId = "client-1.access"
        val vm = vm()
        val s = vm.state.value
        assertEquals(Step.Server, s.step)
        assertEquals("https://mail.example.com/", s.server)
        assertEquals("alice", s.username)
        assertEquals("client-1.access", vm.gate.state.value.clientId)
        assertFalse("no welcome to go back to", vm.back())
    }

    @Test
    fun `a plain server goes straight to the account step`() = runTest {
        setup.probe = { ServerProbe.Ready(server) }
        val vm = vm()
        vm.start()
        vm.onServer("mail.example.com")
        vm.submitServer()
        assertEquals(listOf("mail.example.com"), setup.probed)
        assertEquals(Step.Account, vm.state.value.step)
        assertFalse(vm.state.value.gated)
    }

    @Test
    fun `a gated server shows the gate step with what the gate said`() = runTest {
        setup.probe = { ServerProbe.Gated(server, cloudflare) }
        val vm = vm()
        vm.start()
        vm.onServer("mail.example.com")
        vm.submitServer()
        assertEquals(Step.Gate, vm.state.value.step)
        assertEquals(cloudflare, vm.gate.state.value.info)
        assertTrue(vm.gate.state.value.showToken)
    }

    @Test
    fun `an SSO gate that is not Cloudflare offers the browser only`() = runTest {
        setup.probe = { ServerProbe.Gated(server, GateInfo(GateReason.SignInRequired, GateProvider.Other, "auth.example.com")) }
        val vm = vm()
        vm.start()
        vm.onServer("mail.example.com")
        vm.submitServer()
        assertFalse(vm.gate.state.value.showToken)
    }

    @Test
    fun `a wrong address stays on the server step with the reason`() = runTest {
        setup.probe = { ServerProbe.Failed(SignInError.NotDamail) }
        val vm = vm()
        vm.start()
        vm.onServer("example.org")
        vm.submitServer()
        assertEquals(Step.Server, vm.state.value.step)
        assertEquals(SignInError.NotDamail, vm.state.value.serverError)
        vm.onServer("example.com")
        assertNull("editing clears the error", vm.state.value.serverError)
    }

    @Test
    fun `http addresses are marked insecure`() = runTest {
        val vm = vm()
        vm.onServer(" http://mail.example.com")
        assertTrue(vm.state.value.insecure)
        vm.onServer("https://mail.example.com")
        assertFalse(vm.state.value.insecure)
    }

    @Test
    fun `a service token that passes moves on to the account step, a rejected one stays and says so`() = runTest {
        setup.probe = { ServerProbe.Gated(server, cloudflare) }
        val vm = vm()
        vm.start()
        vm.onServer("mail.example.com")
        vm.submitServer()

        vm.gate.onClientId("id")
        vm.gate.onSecret("secret")
        setup.token = { _, _ -> ServerProbe.Gated(server, cloudflare.copy(reason = GateReason.TokenRejected)) }
        vm.gate.submitToken()
        assertEquals(Step.Gate, vm.state.value.step)
        assertEquals(GateError.TokenRejected, vm.gate.state.value.error)
        assertEquals("the secret stays for another try", "secret", vm.gate.state.value.clientSecret)

        setup.token = { id, secret ->
            assertEquals("id" to "secret", id to secret)
            ServerProbe.Ready(server)
        }
        vm.gate.submitToken()
        assertEquals(Step.Account, vm.state.value.step)
        assertEquals("the secret is not kept in memory once it worked", "", vm.gate.state.value.clientSecret)
    }

    @Test
    fun `the browser sign-in passes when the gate lets the cookies through`() = runTest {
        setup.probe = { ServerProbe.Gated(server, cloudflare) }
        val vm = vm()
        vm.start()
        vm.onServer("mail.example.com")
        vm.submitServer()
        vm.gate.openBrowser()
        assertTrue(vm.gate.state.value.browsing)

        setup.cookies = { ServerProbe.Gated(server, cloudflare) }
        assertFalse("still at the gate's sign-in", vm.gate.onBrowserCookies("CF_AppSession=x"))
        assertTrue(vm.gate.state.value.browsing)
        assertEquals(Step.Gate, vm.state.value.step)

        setup.cookies = { ServerProbe.Ready(server) }
        assertTrue(vm.gate.onBrowserCookies("CF_Authorization=jwt"))
        assertFalse(vm.gate.state.value.browsing)
        assertEquals(Step.Account, vm.state.value.step)
    }

    @Test
    fun `back walks the steps in reverse and skips nothing`() = runTest {
        setup.probe = { ServerProbe.Gated(server, cloudflare) }
        val vm = vm()
        vm.start()
        vm.onServer("mail.example.com")
        vm.submitServer()
        setup.token = { _, _ -> ServerProbe.Ready(server) }
        vm.gate.onClientId("id")
        vm.gate.onSecret("secret")
        vm.gate.submitToken()
        assertEquals(Step.Account, vm.state.value.step)
        assertTrue(vm.back())
        assertEquals(Step.Gate, vm.state.value.step)
        assertTrue(vm.back())
        assertEquals(Step.Server, vm.state.value.step)
        assertTrue(vm.back())
        assertEquals(Step.Welcome, vm.state.value.step)
        assertFalse(vm.back())
    }

    private fun vmAtAccount(): OnboardingViewModel {
        setup.probe = { ServerProbe.Ready(server) }
        val vm = vm()
        vm.start()
        vm.onServer("mail.example.com")
        vm.submitServer()
        vm.onUsername(" alice ")
        vm.onPassword("pw")
        return vm
    }

    @Test
    fun `signing in holds the wizard for the notification step and the end`() = runTest {
        needsNotifications = true
        val vm = vmAtAccount()
        vm.submitAccount()
        assertEquals(listOf(Triple("mail.example.com", " alice ", "pw")), setup.signedIn)
        assertTrue("the session flips to signed-in underneath; the wizard must stay", vm.holding.value)
        assertEquals(Step.Notifications, vm.state.value.step)
        assertEquals("", vm.state.value.password)
        assertFalse("nowhere to go back to after signing in", vm.back())

        vm.notificationsAnswered()
        assertEquals(Step.Done, vm.state.value.step)
        assertEquals(1, asked.size)

        vm.finish()
        assertFalse(vm.holding.value)
        assertFalse("the next run starts fresh", vm.state.value.started)
    }

    @Test
    fun `without the notification step the account goes straight to done`() = runTest {
        needsNotifications = false
        val vm = vmAtAccount()
        vm.submitAccount()
        assertEquals(Step.Done, vm.state.value.step)
        assertTrue(asked.isEmpty())
    }

    @Test
    fun `a rejected sign-in shows the server's message and releases the wizard`() = runTest {
        val vm = vmAtAccount()
        setup.signIn = { _, _, _ -> SignInError.Rejected("用户名或密码错误") }
        vm.submitAccount()
        assertEquals(Step.Account, vm.state.value.step)
        assertEquals(SignInError.Rejected("用户名或密码错误"), vm.state.value.error)
        assertFalse(vm.holding.value)
        assertEquals("the password stays for another try", "pw", vm.state.value.password)
    }

    @Test
    fun `a gate that closed between the steps sends the user back to the gate step`() = runTest {
        val vm = vmAtAccount()
        setup.signIn = { _, _, _ -> SignInError.Gated(cloudflare) }
        vm.submitAccount()
        assertEquals(Step.Gate, vm.state.value.step)
        assertEquals(cloudflare, vm.gate.state.value.info)
        assertNull(vm.state.value.error)
    }

    @Test
    fun `after process death the wizard resumes at its step and asks the server again`() = runTest {
        setup.probe = { ServerProbe.Gated(server, cloudflare) }
        val saved = SavedStateHandle(mapOf("step" to "Gate", "server" to "mail.example.com", "username" to "alice", "gated" to true))
        val vm = vm(saved)
        assertEquals(Step.Gate, vm.state.value.step)
        assertEquals("mail.example.com", vm.state.value.server)
        assertEquals("alice", vm.state.value.username)
        assertEquals(listOf("mail.example.com"), setup.probed)
        assertEquals("the gate's details are back", cloudflare, vm.gate.state.value.info)
    }

    @Test
    fun `passwords and secrets never reach the saved state`() = runTest {
        val saved = SavedStateHandle()
        setup.probe = { ServerProbe.Ready(server) }
        val vm = vm(saved)
        vm.start()
        vm.onServer("mail.example.com")
        vm.submitServer()
        vm.onUsername("alice")
        vm.onPassword("hunter2")
        vm.gate.onSecret("topsecret")
        val keys = saved.keys()
        assertTrue(
            keys.none {
                saved.get<Any>(it)?.toString()?.contains("hunter2") == true ||
                    saved.get<Any>(it)?.toString()?.contains("topsecret") == true
            },
        )
    }
}
