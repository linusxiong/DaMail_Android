package app.damail.android.feature.auth

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import app.damail.android.core.data.session.ServerProbe
import app.damail.android.core.data.session.SetupFlow
import app.damail.android.core.data.session.SignInError
import app.damail.android.core.network.GateInfo
import app.damail.android.core.network.GateProvider
import app.damail.android.core.network.GateReason
import app.damail.android.core.ui.theme.DamailTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Scaffold

/** The wizard rendered for real: each step shows its controls and the whole walk reaches the end. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h2400dp-xxhdpi")
class OnboardingScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val server = "https://mail.example.com/".toHttpUrl()

    private class Setup(private val probe: ServerProbe, private val token: ServerProbe, private val signIn: SignInError?) : SetupFlow {
        val signedIn = mutableListOf<Triple<String, String, String>>()
        val tokens = mutableListOf<Pair<String, String>>()
        override val lastSignIn: Flow<Pair<String, String>> = flowOf("" to "")
        override val lastGateClientId: Flow<String> = flowOf("")

        override suspend fun probe(server: String) = probe

        override suspend fun verifyWithServiceToken(clientId: String, clientSecret: String): ServerProbe {
            tokens += clientId to clientSecret
            return token
        }

        override suspend fun verifyWithGateCookies(cookieHeader: String?) = probe

        override suspend fun signIn(server: String, username: String, password: String): SignInError? {
            signedIn += Triple(server, username, password)
            return signIn
        }

        override fun gateTarget(): HttpUrl? = null
    }

    private fun show(setup: Setup, notifications: Boolean = true): OnboardingViewModel {
        val vm = OnboardingViewModel(setup, { notifications }, {})
        rule.setContent {
            DamailTheme(dynamicColor = false) {
                Scaffold { OnboardingScreen(vm) }
            }
        }
        return vm
    }

    private fun typeInto(index: Int, text: String) = rule.onAllNodes(hasSetTextAction())[index].performTextInput(text)

    /** A click starts a cross-fade between steps; both steps exist until it ends, so wait before touching the next one. */
    private fun click(text: String) {
        rule.onNode(hasText(text) and hasClickAction()).performClick()
        rule.waitForIdle()
    }

    @Test
    fun `through a gate with a service token to the end`() {
        val gate = GateInfo(GateReason.SignInRequired, GateProvider.Cloudflare, "team.example.cloudflareaccess.com")
        val setup = Setup(ServerProbe.Gated(server, gate), ServerProbe.Ready(server), signIn = null)
        val vm = show(setup)

        rule.onNodeWithText("DaMail").assertIsDisplayed()
        click("Get started")

        typeInto(0, "mail.example.com")
        click("Next")

        // The gate step: browser sign-in first, the token below it.
        rule.onNodeWithText("team.example.cloudflareaccess.com").assertIsDisplayed()
        rule.onNodeWithText("Sign in with browser").assertIsDisplayed()
        rule.onNodeWithText("Service token").assertIsDisplayed()
        typeInto(0, "client-id")
        typeInto(1, "client-secret")
        click("Verify")
        assertEquals(listOf("client-id" to "client-secret"), setup.tokens)

        // Account, then the notification question, then the end.
        typeInto(0, "alice")
        typeInto(1, "pw")
        click("Sign in")
        assertEquals(listOf(Triple("mail.example.com", "alice", "pw")), setup.signedIn)
        rule.onNodeWithText("Allow").assertIsDisplayed()
        click("Skip")
        rule.onNodeWithText("All set").assertIsDisplayed()
        click("Open")
        assertEquals(false, vm.holding.value)
    }

    @Test
    fun `the keyboard's go key moves on from the server and the account step`() {
        val setup = Setup(ServerProbe.Ready(server), ServerProbe.Ready(server), null)
        show(setup, notifications = false)
        click("Get started")
        typeInto(0, "mail.example.com")
        rule.onNode(hasSetTextAction()).performImeAction()
        rule.waitForIdle()
        rule.onNodeWithText("Username").assertIsDisplayed()
        rule.onNodeWithText("mail.example.com").assertIsDisplayed()
        typeInto(0, "alice")
        typeInto(1, "pw")
        rule.onAllNodes(hasSetTextAction())[1].performImeAction()
        rule.waitForIdle()
        assertEquals(listOf(Triple("mail.example.com", "alice", "pw")), setup.signedIn)
        rule.onNodeWithText("All set").assertIsDisplayed()
    }

    @Test
    fun `a gate that is not Cloudflare offers the browser only`() {
        val gate = GateInfo(GateReason.SignInRequired, GateProvider.Other, "auth.example.com")
        show(Setup(ServerProbe.Gated(server, gate), ServerProbe.Ready(server), null))
        click("Get started")
        typeInto(0, "mail.example.com")
        click("Next")
        rule.onNodeWithText("Sign in with browser").assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithText("Service token").fetchSemanticsNodes().size)
    }

    @Test
    fun `a wrong address says so and stays on the server step`() {
        show(Setup(ServerProbe.Failed(SignInError.NotDamail), ServerProbe.Ready(server), null))
        click("Get started")
        typeInto(0, "example.org")
        click("Next")
        rule.onNodeWithText("Not a DaMail server").assertIsDisplayed()
    }

    @Test
    fun `without the notification step the account goes straight to the end`() {
        show(Setup(ServerProbe.Ready(server), ServerProbe.Ready(server), null), notifications = false)
        click("Get started")
        typeInto(0, "mail.example.com")
        click("Next")
        typeInto(0, "alice")
        typeInto(1, "pw")
        click("Sign in")
        rule.onNodeWithText("All set").assertIsDisplayed()
    }
}
