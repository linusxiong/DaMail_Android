package app.damail.android.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AccessGateTest {
    private val info = GateInfo(GateReason.SignInRequired, GateProvider.Cloudflare, "team.cloudflareaccess.com")

    @Test
    fun `report raises the challenge and restored clears it and bumps the epoch`() {
        val gate = AccessGate()
        gate.report(info)
        assertEquals(info, gate.challenge.value)
        gate.restored()
        assertNull(gate.challenge.value)
        assertEquals(1, gate.epoch.value)
    }

    @Test
    fun `after postpone the prompt stays quiet for a while`() {
        var now = 0L
        val gate = AccessGate(clock = { now })
        gate.report(info)
        gate.postpone()
        assertNull(gate.challenge.value)
        now = 60_000
        gate.report(info)
        assertNull("still quiet", gate.challenge.value)
        now = 130_000
        gate.report(info)
        assertEquals(info, gate.challenge.value)
    }

    @Test
    fun `the token is loaded once from persistence and saved on change`() {
        var loads = 0
        val saved = mutableListOf<ServiceToken?>()
        val token = ServiceToken("https://mail.example.com:443", "id", "secret")
        val gate =
            AccessGate(
                object : ServiceTokenPersistence {
                    override fun loadToken(): ServiceToken? {
                        loads++
                        return token
                    }

                    override fun saveToken(token: ServiceToken?) {
                        saved += token
                    }
                },
            )
        assertEquals(token, gate.serviceToken())
        gate.serviceToken()
        assertEquals(1, loads)
        gate.setServiceToken(null)
        assertNull(gate.serviceToken())
        assertEquals(listOf<ServiceToken?>(null), saved)
    }

    @Test
    fun `the secret never shows up in toString`() {
        val text = ServiceToken("https://mail.example.com:443", "client-id-123", "super-secret").toString()
        assert("super-secret" !in text && "client-id-123" !in text)
    }
}
