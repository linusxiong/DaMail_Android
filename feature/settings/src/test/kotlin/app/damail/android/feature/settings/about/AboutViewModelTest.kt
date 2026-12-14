package app.damail.android.feature.settings.about

import app.damail.android.core.model.LatestRelease
import app.damail.android.core.model.UpdateStatus
import app.damail.android.core.network.DamailException
import app.damail.android.feature.settings.MainDispatcherRule
import app.damail.android.feature.settings.UpdateSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class AboutViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val requests = ArrayList<Boolean>()
    private var next: () -> UpdateStatus = { UpdateStatus() }

    private val source = UpdateSource { refresh ->
        requests += refresh
        next()
    }

    @Test
    fun `loads the server's update status on open`() = runTest(main.dispatcher) {
        val release = LatestRelease(tag = "v1.2.0", url = "https://github.com/example/damail/releases/tag/v1.2.0")
        next = { UpdateStatus(enabled = true, repo = "example/damail", latest = release, checkedAt = "2026-12-14T10:00:00Z") }
        val vm = AboutViewModel(source, "0.1.0")
        assertTrue(vm.state.value.loading)
        advanceUntilIdle()
        val state = vm.state.value
        assertFalse(state.loading)
        assertEquals("0.1.0", state.versionName)
        assertEquals(release, state.updates?.latest)
        assertEquals(listOf(false), requests)
    }

    @Test
    fun `check asks the server to refresh`() = runTest(main.dispatcher) {
        val vm = AboutViewModel(source, "0.1.0")
        advanceUntilIdle()
        next = { UpdateStatus(enabled = true, error = "rate limited") }
        vm.check()
        assertTrue(vm.state.value.loading)
        advanceUntilIdle()
        assertEquals(listOf(false, true), requests)
        assertEquals("rate limited", vm.state.value.updates?.error)
    }

    @Test
    fun `a request failure keeps the previous status and exposes the error`() = runTest(main.dispatcher) {
        next = { UpdateStatus(enabled = true, repo = "example/damail") }
        val vm = AboutViewModel(source, "0.1.0")
        advanceUntilIdle()
        next = { throw DamailException.Network(IOException("offline")) }
        vm.check()
        advanceUntilIdle()
        assertNotNull(vm.state.value.error)
        assertNotNull(vm.state.value.updates)
        next = { UpdateStatus(enabled = true) }
        vm.check()
        advanceUntilIdle()
        assertNull(vm.state.value.error)
    }
}
