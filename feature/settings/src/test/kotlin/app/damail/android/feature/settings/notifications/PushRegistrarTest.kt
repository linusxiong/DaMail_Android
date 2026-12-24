package app.damail.android.feature.settings.notifications

import app.damail.android.core.data.session.Session
import app.damail.android.core.data.session.SessionState
import app.damail.android.core.model.WebPushConfig
import app.damail.android.core.network.DamailException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.testTimeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Models the library: [distributor] is what resolves by default (null = several installed and no default, the user has
 * to pick), a distributor picked or put back by [use] is remembered, and the last unregister forgets it.
 */
private class FakeConnector : PushConnector {
    var distributor: String? = "io.heckel.ntfy"
    var registered = false
    val calls = ArrayList<String>()
    var vapidValid = true
    var registerFails: Throwable? = null
    val installed = mutableSetOf("io.heckel.ntfy", "org.unifiedpush.distributor.fcm")

    /** Installed but never opened (or force-stopped): broadcasts to these are dropped. */
    val stopped = mutableSetOf<String>()
    private var picked: String? = null

    /** The user chose [distributor] in the system picker (nothing the registrar did). */
    fun pick(distributor: String) {
        picked = distributor
    }

    override fun distributor(): String? = picked ?: distributor

    override fun saved(): String? = picked ?: distributor.takeIf { registered }

    override fun use(distributor: String) {
        calls += "use $distributor"
        picked = distributor
    }

    override fun isInstalled(distributor: String): Boolean = distributor in installed

    override fun isStopped(distributor: String): Boolean = distributor in stopped

    override fun register(vapidKey: String, description: String): Boolean {
        registerFails?.let { throw it }
        calls += "register $vapidKey $description"
        registered = vapidValid
        return vapidValid
    }

    override fun unregister() {
        calls += "unregister"
        registered = false
        picked = null
    }

    override fun isRegistered(): Boolean = registered || picked != null
}

private class FakeChannels : ChannelGateway {
    var support: ServerSupport = ServerSupport.Supported("VAPIDKEY")
    val calls = ArrayList<String>()
    var nextId = 7L
    var createFailure: DamailException? = null
    var updateGone = false
    var deleteHang: CompletableDeferred<Unit>? = null
    var deleteFailure: Exception? = null

    /** Ids the server lists; null = the list cannot be read. */
    var listed: Set<Long>? = setOf(3L, 7L)

    /** How many times the server was asked what it can do (one list request, one VAPID request when it has Web Push). */
    var probeCalls = 0

    /** Runs after the server put its answer together and before the app has it (a slow network). */
    var whileProbing: (suspend () -> Unit)? = null

    override suspend fun probe(): ServerChannels {
        probeCalls++
        val answer = ServerChannels(support, listed)
        whileProbing?.invoke()
        return answer
    }

    override suspend fun create(name: String, config: WebPushConfig): Long {
        createFailure?.let {
            calls += "create failed"
            throw it
        }
        calls += "create $name ${config.endpoint}"
        return nextId++
    }

    override suspend fun update(id: Long, config: WebPushConfig): Boolean {
        if (updateGone) {
            calls += "update $id gone"
            return false
        }
        calls += "update $id ${config.endpoint}"
        return true
    }

    override suspend fun delete(id: Long) {
        deleteHang?.await()
        deleteFailure?.let { throw it }
        calls += "delete $id"
    }
}

private class FakeRegistrations : PushRegistrations {
    var value: PushRegistration? = null

    override suspend fun load() = value

    override suspend fun save(registration: PushRegistration) {
        value = registration
    }

    override suspend fun clear() {
        value = null
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class PushRegistrarTest {
    private val alice = SessionState.SignedIn(Session("https://mail.example.com/", 1, "alice"))
    private val aliceKey = "https://mail.example.com/#1"
    private val bob = SessionState.SignedIn(Session("https://mail.example.com/", 2, "bob"))

    private val connector = FakeConnector()
    private val channels = FakeChannels()
    private val registrations = FakeRegistrations()
    private val errors = ArrayList<Throwable>()

    private class Setup(val registrar: PushRegistrar, val session: MutableStateFlow<SessionState>, val enabled: MutableStateFlow<Boolean>)

    private fun TestScope.setup(
        initial: SessionState = alice,
        enabled: Boolean = true,
        retryDelays: List<Long> = listOf(1_000, 5_000),
    ): Setup {
        val session = MutableStateFlow(initial)
        val switch = MutableStateFlow(enabled)
        val registrar =
            PushRegistrar(
                session = session,
                enabled = switch,
                connector = connector,
                channels = channels,
                registrations = registrations,
                deviceName = "DaMail Android · Pixel",
                scope = this,
                remoteTimeoutMillis = 3_000,
                retryDelaysMillis = retryDelays,
                clock = testTimeSource,
                onError = { errors += it },
            )
        return Setup(registrar, session, switch)
    }

    private val digest = PushRegistrar.digestOf(WebPushConfig("https://push.example.com/up/one", "P", "A"))

    // ---- registering ------------------------------------------------------------------------

    @Test
    fun `signed in with the switch on and a supporting server registers with the distributor`() = runTest {
        val s = setup()
        s.registrar.reconcile()
        assertEquals(listOf("register VAPIDKEY DaMail Android · Pixel"), connector.calls)
        // Registered with the distributor, but no endpoint yet: the row shows, with no distributor value.
        assertEquals(PushUiState(supported = true, distributor = null), s.registrar.state.value)
    }

    @Test
    fun `the run loop reconciles on start and when the session or the switch changes`() = runTest {
        val s = setup(initial = SessionState.Loading)
        val job = launch { s.registrar.run() }
        runCurrent()
        assertEquals(emptyList<String>(), connector.calls)

        s.session.value = alice
        runCurrent()
        assertEquals(1, connector.calls.count { it.startsWith("register") })

        s.enabled.value = false
        runCurrent()
        assertEquals(listOf("unregister", "use io.heckel.ntfy"), connector.calls.takeLast(2))
        assertEquals(PushUiState(), s.registrar.state.value)
        job.cancel()
    }

    @Test
    fun `nothing happens before the session is known or while signed out without a registration`() = runTest {
        val loading = setup(initial = SessionState.Loading)
        loading.registrar.reconcile()
        val out = setup(initial = SessionState.SignedOut)
        out.registrar.reconcile()
        assertEquals(emptyList<String>(), connector.calls)
        assertEquals(emptyList<String>(), channels.calls)
    }

    @Test
    fun `a server without Web Push gets no registration and an existing one is dropped locally`() = runTest {
        channels.support = ServerSupport.Unsupported
        registrations.value = PushRegistration(aliceKey, 3, digest)
        connector.registered = true
        val s = setup()
        s.registrar.reconcile()
        assertEquals(listOf("unregister", "use io.heckel.ntfy"), connector.calls)
        assertNull(registrations.value)
        assertEquals(emptyList<String>(), channels.calls) // no request: the route does not exist there
        assertFalse(s.registrar.state.value.supported)
    }

    @Test
    fun `an unreachable server changes nothing`() = runTest {
        channels.support = ServerSupport.Unknown
        registrations.value = PushRegistration(aliceKey, 3, digest)
        connector.registered = true
        val s = setup()
        s.registrar.reconcile()
        assertEquals(emptyList<String>(), connector.calls)
        assertEquals(PushRegistration(aliceKey, 3, digest), registrations.value)
    }

    @Test
    fun `without a distributor the row shows but nothing is registered`() = runTest {
        connector.distributor = null
        val s = setup()
        s.registrar.reconcile()
        assertEquals(emptyList<String>(), connector.calls)
        assertEquals(PushUiState(supported = true, distributor = null), s.registrar.state.value)
    }

    @Test
    fun `a distributor in the stopped state is not sent a registration it would drop`() = runTest {
        connector.stopped += "io.heckel.ntfy" // installed, never opened
        val s = setup()
        s.registrar.reconcile()
        assertEquals(emptyList<String>(), connector.calls)
        // The row shows and says "Off": a tap starts the distributor.
        assertEquals(PushUiState(supported = true, distributor = null), s.registrar.state.value)

        connector.stopped.clear() // the link flow opened it
        s.registrar.reconcile()
        assertEquals(listOf("register VAPIDKEY DaMail Android · Pixel"), connector.calls)
    }

    @Test
    fun `a stopped distributor does not undo a registration we have`() = runTest {
        registrations.value = PushRegistration(aliceKey, 3, digest)
        connector.registered = true
        connector.stopped += "io.heckel.ntfy"
        val s = setup()
        s.registrar.reconcile()
        assertEquals(emptyList<String>(), connector.calls)
        assertEquals(PushRegistration(aliceKey, 3, digest), registrations.value)
        assertEquals(emptyList<String>(), channels.calls)
    }

    @Test
    fun `a VAPID key the connector refuses is treated like no support`() = runTest {
        connector.vapidValid = false
        val s = setup()
        s.registrar.reconcile()
        assertFalse(s.registrar.state.value.supported)
        assertNull(registrations.value)
    }

    @Test
    fun `an unexpected failure is reported and does not escape`() = runTest {
        connector.registerFails = IllegalStateException("boom")
        val s = setup()
        s.registrar.reconcile()
        assertEquals(1, errors.size)
    }

    // ---- the endpoint -----------------------------------------------------------------------

    @Test
    fun `the first endpoint creates the channel and remembers it without the endpoint itself`() = runTest {
        val s = setup()
        s.registrar.reconcile()
        s.registrar.onNewEndpoint("https://push.example.com/up/one", "P", "A")
        assertEquals(listOf("create DaMail Android · Pixel https://push.example.com/up/one"), channels.calls)
        assertEquals(PushRegistration(aliceKey, 7, digest, "io.heckel.ntfy"), registrations.value)
        assertEquals(PushUiState(supported = true, distributor = "io.heckel.ntfy"), s.registrar.state.value)
        assertFalse(registrations.value.toString().contains("push.example.com"))
    }

    @Test
    fun `the same endpoint announced again changes nothing`() = runTest {
        val s = setup()
        s.registrar.reconcile()
        s.registrar.onNewEndpoint("https://push.example.com/up/one", "P", "A")
        s.registrar.onNewEndpoint("https://push.example.com/up/one", "P", "A")
        assertEquals(1, channels.calls.size)
    }

    @Test
    fun `a new endpoint or new keys patch the channel we have`() = runTest {
        registrations.value = PushRegistration(aliceKey, 3, digest)
        val s = setup()
        s.registrar.reconcile()
        s.registrar.onNewEndpoint("https://push.example.com/up/two", "P", "A")
        assertEquals(listOf("update 3 https://push.example.com/up/two"), channels.calls)
        assertEquals(3L, registrations.value?.channelId)
        assertEquals(PushRegistrar.digestOf(WebPushConfig("https://push.example.com/up/two", "P", "A")), registrations.value?.digest)

        s.registrar.onNewEndpoint("https://push.example.com/up/two", "P2", "A")
        assertEquals(2, channels.calls.size)
    }

    @Test
    fun `a channel that is gone is created again`() = runTest {
        registrations.value = PushRegistration(aliceKey, 3, "stale")
        channels.updateGone = true
        val s = setup()
        s.registrar.reconcile()
        s.registrar.onNewEndpoint("https://push.example.com/up/one", "P", "A")
        assertEquals(listOf("update 3 gone", "create DaMail Android · Pixel https://push.example.com/up/one"), channels.calls)
        assertEquals(7L, registrations.value?.channelId)
    }

    @Test
    fun `an endpoint without keys is ignored`() = runTest {
        val s = setup()
        s.registrar.reconcile()
        s.registrar.onNewEndpoint("https://push.example.com/up/one", null, "A")
        s.registrar.onNewEndpoint("https://push.example.com/up/one", "P", "")
        assertEquals(emptyList<String>(), channels.calls)
    }

    @Test
    fun `a late endpoint after the switch went off or the user signed out is dropped`() = runTest {
        val off = setup(enabled = false)
        off.registrar.onNewEndpoint("https://push.example.com/up/one", "P", "A")
        val out = setup(initial = SessionState.SignedOut)
        out.registrar.onNewEndpoint("https://push.example.com/up/one", "P", "A")
        assertEquals(emptyList<String>(), channels.calls)
        assertNull(registrations.value)
    }

    @Test
    fun `a network failure is retried with growing waits, then left to the next start`() = runTest {
        channels.createFailure = DamailException.Network(java.io.IOException("offline"))
        val s = setup()
        s.registrar.reconcile()
        s.registrar.onNewEndpoint("https://push.example.com/up/one", "P", "A")
        assertEquals(1, channels.calls.count { it == "create failed" })
        assertNull(registrations.value)

        advanceTimeBy(1_001)
        runCurrent()
        assertEquals(2, channels.calls.count { it == "create failed" })
        channels.createFailure = null
        advanceTimeBy(5_001)
        runCurrent()
        assertEquals(PushRegistration(aliceKey, 7, digest, "io.heckel.ntfy"), registrations.value)
        advanceUntilIdle()
        assertEquals(1, channels.calls.count { it.startsWith("create DaMail") })
    }

    @Test
    fun `retries stop after the list and for failures that cannot get better`() = runTest {
        channels.createFailure = DamailException.Network(java.io.IOException("offline"))
        val s = setup()
        s.registrar.reconcile()
        s.registrar.onNewEndpoint("https://push.example.com/up/one", "P", "A")
        advanceUntilIdle()
        assertEquals(3, channels.calls.count { it == "create failed" }) // first try plus two retries

        channels.calls.clear()
        channels.createFailure = DamailException.Http(400, "bad config")
        s.registrar.onNewEndpoint("https://push.example.com/up/two", "P", "A")
        advanceUntilIdle()
        assertEquals(1, channels.calls.count { it == "create failed" })
    }

    // ---- one registration at a time -------------------------------------------------------------

    private val registerCall = "register VAPIDKEY DaMail Android · Pixel"

    @Test
    fun `triggers that come together ask the distributor once`() = runTest {
        // Back from the distributor's link page: the session, the resumed screen and the picker all refresh.
        channels.whileProbing = { delay(300) }
        val s = setup()
        repeat(4) { s.registrar.refresh() }
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(listOf(registerCall), connector.calls)

        s.registrar.onNewEndpoint("https://push.example.com/up/one", "P", "A")
        assertEquals(listOf("create DaMail Android · Pixel https://push.example.com/up/one"), channels.calls)
    }

    @Test
    fun `after the answer, a failure or an unregister the next reconcile asks again`() = runTest {
        val s = setup()
        s.registrar.reconcile()
        s.registrar.onNewEndpoint("https://push.example.com/up/one", "P", "A")
        s.registrar.reconcile()
        assertEquals(2, connector.calls.count { it == registerCall })

        s.registrar.onRegistrationFailed()
        s.registrar.reconcile()
        assertEquals(3, connector.calls.count { it == registerCall })

        s.registrar.onUnregistered()
        s.registrar.reconcile()
        assertEquals(4, connector.calls.count { it == registerCall })
    }

    @Test
    fun `an answer that never comes does not block registering for good`() = runTest {
        val s = setup()
        s.registrar.reconcile()
        advanceTimeBy(29_000)
        s.registrar.reconcile()
        assertEquals(1, connector.calls.size)
        advanceTimeBy(1_001)
        s.registrar.reconcile()
        assertEquals(listOf(registerCall, registerCall), connector.calls)
    }

    @Test
    fun `another distributor or another server key does not wait for the old answer`() = runTest {
        connector.pick("io.heckel.ntfy")
        val s = setup()
        s.registrar.reconcile()
        connector.pick("org.unifiedpush.distributor.fcm")
        s.registrar.reconcile()
        assertEquals(2, connector.calls.size)

        channels.support = ServerSupport.Supported("OTHERKEY")
        s.registrar.reconcile()
        assertEquals("register OTHERKEY DaMail Android · Pixel", connector.calls.last())
    }

    @Test
    fun `switching off and on again does not wait for the dropped registration`() = runTest {
        val s = setup()
        s.registrar.reconcile()
        s.enabled.value = false
        s.registrar.reconcile()
        s.enabled.value = true
        s.registrar.reconcile()
        assertEquals(listOf(registerCall, "unregister", "use io.heckel.ntfy", registerCall), connector.calls)
    }

    // ---- a channel the server deleted ---------------------------------------------------------

    @Test
    fun `a channel created while the server was being asked is not taken for a deleted one`() = runTest {
        channels.listed = emptySet() // the list is from before our channel existed
        val s = setup()
        channels.whileProbing = { s.registrar.onNewEndpoint("https://push.example.com/up/one", "P", "A") }
        s.registrar.reconcile()
        assertFalse(connector.calls.contains("unregister"))
        assertEquals(PushRegistration(aliceKey, 7, digest), registrations.value)
    }

    @Test
    fun `when the distributor was uninstalled the next one takes over the channel`() = runTest {
        registrations.value = PushRegistration(aliceKey, 3, digest, "io.heckel.ntfy")
        connector.installed -= "io.heckel.ntfy"
        connector.distributor = "app.damail.android"
        connector.installed += "app.damail.android"
        val s = setup()
        s.registrar.reconcile()
        // Dropped by us, ahead of asking the library: it would send itself an "unregistered" event.
        assertEquals(listOf("unregister", "register VAPIDKEY DaMail Android · Pixel"), connector.calls)
        assertEquals(emptyList<String>(), channels.calls)

        // Another look before the answer neither drops the new registration nor asks twice.
        s.registrar.reconcile()
        assertEquals(2, connector.calls.size)

        s.registrar.onNewEndpoint("https://push.example.com/up/next", "P2", "A2")
        assertEquals(listOf("update 3 https://push.example.com/up/next"), channels.calls)
        assertEquals("app.damail.android", registrations.value?.distributor)
        assertEquals(PushUiState(supported = true, distributor = "app.damail.android"), s.registrar.state.value)
    }

    @Test
    fun `when the only distributor was uninstalled its channel is deleted`() = runTest {
        registrations.value = PushRegistration(aliceKey, 3, digest, "io.heckel.ntfy")
        connector.installed -= "io.heckel.ntfy"
        connector.distributor = null
        val s = setup()
        s.registrar.reconcile()
        assertEquals(listOf("unregister"), connector.calls)
        assertEquals(listOf("delete 3"), channels.calls)
        assertNull(registrations.value)
        assertEquals(PushUiState(supported = true), s.registrar.state.value)
    }

    @Test
    fun `a registration from before the distributor was stored learns it from the next announcement`() = runTest {
        registrations.value = PushRegistration(aliceKey, 3, digest)
        connector.registered = true
        val s = setup()
        s.registrar.onNewEndpoint("https://push.example.com/up/one", "P", "A")
        assertEquals(PushRegistration(aliceKey, 3, digest, "io.heckel.ntfy"), registrations.value)
        assertEquals(emptyList<String>(), channels.calls)
    }

    @Test
    fun `choosing a distributor registers with it`() = runTest {
        registrations.value = PushRegistration(aliceKey, 3, digest, "io.heckel.ntfy")
        connector.registered = true
        val s = setup()
        s.registrar.use("org.unifiedpush.distributor.fcm")
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("use org.unifiedpush.distributor.fcm", "register VAPIDKEY DaMail Android · Pixel"), connector.calls)
        assertEquals("org.unifiedpush.distributor.fcm", s.registrar.state.value.distributor)
    }

    @Test
    fun `a channel the server no longer lists is made again with a fresh registration`() = runTest {
        registrations.value = PushRegistration(aliceKey, 3, digest)
        connector.registered = true
        channels.listed = setOf(9L) // ours (3) is gone
        val s = setup()
        s.registrar.reconcile()
        // New registration (new token, keys, endpoint) on the distributor the user had, the stale record dropped.
        assertEquals(listOf("unregister", "use io.heckel.ntfy", "register VAPIDKEY DaMail Android · Pixel"), connector.calls)
        assertNull(registrations.value)
        assertEquals(PushUiState(supported = true, distributor = null), s.registrar.state.value)
        assertEquals(emptyList<String>(), channels.calls) // nothing deleted: it is gone already

        // The distributor answers with the fresh endpoint: a new channel.
        s.registrar.onNewEndpoint("https://push.example.com/up/fresh", "P2", "A2")
        assertEquals(listOf("create DaMail Android · Pixel https://push.example.com/up/fresh"), channels.calls)
        assertEquals(7L, registrations.value?.channelId)
        assertEquals(PushUiState(supported = true, distributor = "io.heckel.ntfy"), s.registrar.state.value)
    }

    @Test
    fun `a channel that is still listed is left alone`() = runTest {
        registrations.value = PushRegistration(aliceKey, 3, digest)
        connector.registered = true
        val s = setup()
        s.registrar.reconcile()
        assertEquals(listOf("register VAPIDKEY DaMail Android · Pixel"), connector.calls)
        assertEquals(PushRegistration(aliceKey, 3, digest), registrations.value)
        assertEquals(1, channels.probeCalls) // one look at the server decides support and whether our channel is there
        assertEquals("io.heckel.ntfy", s.registrar.state.value.distributor)
    }

    @Test
    fun `when the list cannot be read nothing is healed`() = runTest {
        registrations.value = PushRegistration(aliceKey, 3, digest)
        connector.registered = true
        channels.listed = null
        val s = setup()
        s.registrar.reconcile()
        assertEquals(listOf("register VAPIDKEY DaMail Android · Pixel"), connector.calls)
        assertEquals(PushRegistration(aliceKey, 3, digest), registrations.value)
    }

    @Test
    fun `healing happens once per reconcile and only for a registration we have`() = runTest {
        // Nothing stored: nothing to heal, and still one look at the server.
        val fresh = setup()
        fresh.registrar.reconcile()
        assertEquals(listOf("register VAPIDKEY DaMail Android · Pixel"), connector.calls)
        assertEquals(1, channels.probeCalls)

        registrations.value = PushRegistration(aliceKey, 3, digest)
        connector.registered = true
        channels.listed = emptySet()
        connector.calls.clear()
        fresh.registrar.reconcile()
        assertEquals(1, connector.calls.count { it == "unregister" })
        // Record gone: the next reconcile does not unregister again.
        fresh.registrar.reconcile()
        assertEquals(1, connector.calls.count { it == "unregister" })
        assertEquals(3, channels.probeCalls) // one per reconcile, never more
    }

    @Test
    fun `a channel is not healed when the server is unreachable, and another user starts over once`() = runTest {
        registrations.value = PushRegistration(aliceKey, 3, digest)
        connector.registered = true
        channels.listed = emptySet()
        channels.support = ServerSupport.Unknown
        setup().registrar.reconcile()
        assertEquals(emptyList<String>(), connector.calls)
        assertEquals(PushRegistration(aliceKey, 3, digest), registrations.value)

        channels.support = ServerSupport.Supported("VAPIDKEY")
        setup(initial = bob).registrar.reconcile()
        // The old user's record is dropped by the user change, not healed a second time.
        assertEquals(listOf("unregister", "use io.heckel.ntfy", "register VAPIDKEY DaMail Android · Pixel"), connector.calls)
    }

    @Test
    fun `a healed registration without a chosen distributor does not invent one`() = runTest {
        registrations.value = PushRegistration(aliceKey, 3, digest)
        connector.registered = false // nothing saved at the connector
        connector.distributor = "io.heckel.ntfy"
        channels.listed = emptySet()
        val s = setup()
        s.registrar.reconcile()
        assertFalse(connector.calls.any { it.startsWith("use") })
        assertNull(registrations.value)
    }

    // ---- switching off, signing out, other users ----------------------------------------------

    @Test
    fun `switching off deletes the channel while the session is valid and unregisters`() = runTest {
        registrations.value = PushRegistration(aliceKey, 3, digest)
        connector.registered = true
        val s = setup(enabled = false)
        s.registrar.reconcile()
        assertEquals(listOf("delete 3"), channels.calls)
        assertEquals(listOf("unregister", "use io.heckel.ntfy"), connector.calls)
        assertNull(registrations.value)
        assertEquals(PushUiState(), s.registrar.state.value)
    }

    @Test
    fun `a session that ended only unregisters locally`() = runTest {
        registrations.value = PushRegistration(aliceKey, 3, digest)
        connector.registered = true
        val s = setup(initial = SessionState.SignedOut)
        s.registrar.reconcile()
        assertEquals(emptyList<String>(), channels.calls)
        assertEquals(listOf("unregister", "use io.heckel.ntfy"), connector.calls)
        assertNull(registrations.value)
    }

    @Test
    fun `another user on the same install starts over without touching the old channel`() = runTest {
        registrations.value = PushRegistration(aliceKey, 3, digest)
        connector.registered = true
        val s = setup(initial = bob)
        s.registrar.reconcile()
        assertEquals(emptyList<String>(), channels.calls.filter { it.startsWith("delete") })
        assertEquals(listOf("unregister", "use io.heckel.ntfy", "register VAPIDKEY DaMail Android · Pixel"), connector.calls)
        assertNull(registrations.value)
    }

    @Test
    fun `signing out deletes the channel first and the local cleanup follows from the session`() = runTest {
        registrations.value = PushRegistration(aliceKey, 3, digest)
        connector.registered = true
        val s = setup()
        val order = ArrayList<String>()
        s.registrar.signOutAfterCleanup {
            order += "signOut after ${channels.calls}"
            s.session.value = SessionState.SignedOut
        }
        assertEquals(listOf("signOut after [delete 3]"), order)

        s.registrar.reconcile()
        assertEquals(listOf("unregister", "use io.heckel.ntfy"), connector.calls)
        assertNull(registrations.value)
        assertEquals(listOf("delete 3"), channels.calls) // not deleted a second time
    }

    @Test
    fun `a server that does not answer cannot hold sign-out back`() = runTest {
        registrations.value = PushRegistration(aliceKey, 3, digest)
        channels.deleteHang = CompletableDeferred()
        val s = setup()
        var signedOut = false
        val job = launch { s.registrar.signOutAfterCleanup { signedOut = true } }
        runCurrent()
        assertFalse(signedOut)
        advanceTimeBy(3_001)
        runCurrent()
        assertTrue(signedOut)
        job.join()
    }

    @Test
    fun `a failing delete cannot stop sign-out either`() = runTest {
        registrations.value = PushRegistration(aliceKey, 3, digest)
        channels.deleteFailure = IllegalStateException("server on fire")
        val s = setup()
        var signedOut = false
        s.registrar.signOutAfterCleanup { signedOut = true }
        assertTrue(signedOut)
    }

    @Test
    fun `sign-out without a registration makes no request`() = runTest {
        val s = setup()
        s.registrar.signOutAfterCleanup {}
        assertEquals(emptyList<String>(), channels.calls)
    }

    // ---- the distributor choice belongs to the device ---------------------------------------------

    /** Two distributors installed, no default: the user picked ntfy once, in the system picker. */
    private fun twoDistributorsPickedNtfy() {
        connector.distributor = null
        connector.pick("io.heckel.ntfy")
    }

    @Test
    fun `switching off and on again registers with the same distributor without a picker`() = runTest {
        twoDistributorsPickedNtfy()
        val s = setup()
        s.registrar.reconcile()
        s.registrar.onNewEndpoint("https://push.example.com/up/one", "P", "A")
        assertEquals("io.heckel.ntfy", s.registrar.state.value.distributor)

        s.enabled.value = false
        s.registrar.reconcile()
        assertNull(registrations.value)
        assertEquals(PushUiState(), s.registrar.state.value)
        // The library forgot the choice with the registration; it is back.
        assertEquals("io.heckel.ntfy", connector.saved())
        connector.calls.clear()

        s.enabled.value = true
        s.registrar.reconcile()
        assertEquals(listOf("register VAPIDKEY DaMail Android · Pixel"), connector.calls)
        s.registrar.onNewEndpoint("https://push.example.com/up/two", "P2", "A2")
        assertEquals(PushUiState(supported = true, distributor = "io.heckel.ntfy"), s.registrar.state.value)
    }

    @Test
    fun `signing out and in again registers with the same distributor without a picker`() = runTest {
        twoDistributorsPickedNtfy()
        val s = setup()
        s.registrar.reconcile()
        s.registrar.onNewEndpoint("https://push.example.com/up/one", "P", "A")

        s.session.value = SessionState.SignedOut
        s.registrar.reconcile()
        assertEquals("io.heckel.ntfy", connector.saved())
        // Signed out at the next start too: nothing is lost on the way.
        s.registrar.reconcile()
        assertEquals("io.heckel.ntfy", connector.saved())
        connector.calls.clear()

        s.session.value = alice
        s.registrar.reconcile()
        assertEquals(listOf("register VAPIDKEY DaMail Android · Pixel"), connector.calls)
        assertTrue(connector.registered)
    }

    @Test
    fun `another user and an unsupported server also keep the choice`() = runTest {
        twoDistributorsPickedNtfy()
        val s = setup()
        s.registrar.reconcile()
        s.registrar.onNewEndpoint("https://push.example.com/up/one", "P", "A")

        channels.support = ServerSupport.Unsupported
        s.registrar.reconcile()
        assertEquals("io.heckel.ntfy", connector.saved())

        channels.support = ServerSupport.Supported("VAPIDKEY")
        s.registrar.reconcile()
        s.registrar.onNewEndpoint("https://push.example.com/up/two", "P", "A")
        s.session.value = bob
        connector.calls.clear()
        s.registrar.reconcile()
        assertEquals(listOf("unregister", "use io.heckel.ntfy", "register VAPIDKEY DaMail Android · Pixel"), connector.calls)
    }

    @Test
    fun `a distributor that is not installed any more is not put back`() = runTest {
        twoDistributorsPickedNtfy()
        val s = setup()
        s.registrar.reconcile()
        s.registrar.onNewEndpoint("https://push.example.com/up/one", "P", "A")
        connector.installed.remove("io.heckel.ntfy") // uninstalled since

        s.enabled.value = false
        s.registrar.reconcile()
        assertEquals(listOf("register VAPIDKEY DaMail Android · Pixel", "unregister"), connector.calls)
        assertNull(connector.saved())
    }

    @Test
    fun `a distributor that unregistered us is not restored either`() = runTest {
        twoDistributorsPickedNtfy()
        val s = setup()
        s.registrar.reconcile()
        s.registrar.onNewEndpoint("https://push.example.com/up/one", "P", "A")
        connector.calls.clear()
        // What the library does before it tells us: forget the registration and the distributor.
        connector.unregister()
        connector.calls.clear()

        s.registrar.onUnregistered()
        assertEquals(emptyList<String>(), connector.calls)
        assertNull(registrations.value)
        assertNull(connector.saved())
    }

    // ---- the distributor ends it ---------------------------------------------------------------

    @Test
    fun `when the distributor unregisters us the channel goes too`() = runTest {
        registrations.value = PushRegistration(aliceKey, 3, digest)
        val s = setup()
        s.registrar.reconcile()
        s.registrar.onUnregistered()
        assertEquals(listOf("delete 3"), channels.calls)
        assertNull(registrations.value)
        assertNull(s.registrar.state.value.distributor)
        // The connector already dropped its side; calling it again would be a second UNREGISTER.
        assertFalse(connector.calls.contains("unregister"))
    }

    @Test
    fun `refresh runs a reconcile in the scope`() = runTest {
        val s = setup()
        s.registrar.refresh()
        advanceUntilIdle()
        assertEquals(1, connector.calls.count { it.startsWith("register") })
    }
}
