package app.damail.android.feature.settings.update

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class AppUpdaterTest {
    @get:Rule val tmp = TemporaryFolder()

    private val day = TimeUnit.HOURS.toMillis(24)
    private var clock = 10 * day

    private fun release(code: Long) = AppRelease(
        versionName = "1.${code / 100 % 100}.${code % 100}",
        versionCode = code,
        apkUrl = "https://repo.example.com/repo/${PKG}_$code.apk",
        size = 4,
        sha256 = "a".repeat(64),
    )

    private class FakePlatform : UpdatePlatform {
        var installed = 10100L
        var signer = SIGNER
        var byUpdaterApp = false
        var verifies = true
        var installFails = false
        val installedFiles = ArrayList<File>()

        override fun installedVersionCode() = installed

        override fun signedWith(sha256Hex: String) = sha256Hex == signer

        override fun installedByUpdaterApp() = byUpdaterApp

        override fun verify(file: File, versionCode: Long, signerSha256: String) = verifies

        override suspend fun install(file: File) {
            if (installFails) throw IOException("no session")
            installedFiles += file
        }
    }

    private class FakePrefs : UpdatePrefs {
        val auto = MutableStateFlow<Boolean?>(null)
        var check: Pair<Long, AppRelease?>? = null
        var dismissedCode: Long? = null
        override val autoCheck: Flow<Boolean?> = auto

        override suspend fun setAutoCheck(on: Boolean) {
            auto.value = on
        }

        override suspend fun lastCheck() = check

        override suspend fun saveCheck(at: Long, release: AppRelease?) {
            check = at to release
        }

        override suspend fun dismissed() = dismissedCode

        override suspend fun setDismissed(versionCode: Long) {
            dismissedCode = versionCode
        }
    }

    private val platform = FakePlatform()
    private val prefs = FakePrefs()
    private var latest: () -> AppRelease? = { null }
    private var requests = 0
    private val source = ReleaseSource {
        requests++
        latest()
    }
    private var download: (AppRelease) -> File = { File(tmp.root, "${it.versionCode}.apk").apply { writeText("data") } }
    private val downloader = ApkDownloader { release, onProgress ->
        onProgress(0.5f)
        download(release)
    }
    private val cleaned = ArrayList<Long>()

    private fun TestScope.updater(config: UpdateConfig = UpdateConfig(INDEX_URL, SIGNER)) =
        AppUpdater(config, platform, source, downloader, prefs, this, now = { clock }, cleanDownloads = { cleaned += it })

    @Test
    fun `a manual check finds a newer version without prompting`() = runTest {
        latest = { release(10200) }
        val updater = updater()
        advanceUntilIdle()
        updater.check()
        advanceUntilIdle()
        assertEquals(UpdateState.Available(release(10200)), updater.state.value)
        assertNull(updater.prompt.value)
        assertEquals(clock to release(10200), prefs.check)
    }

    @Test
    fun `the same or an older version is up to date`() = runTest {
        latest = { release(10100) }
        val updater = updater()
        updater.check()
        advanceUntilIdle()
        assertEquals(UpdateState.Idle(clock), updater.state.value)
    }

    @Test
    fun `a failed manual check says so and keeps the known release`() = runTest {
        prefs.check = 0L to release(10200)
        latest = { throw IOException("offline") }
        val updater = updater()
        advanceUntilIdle()
        updater.check()
        advanceUntilIdle()
        assertEquals(UpdateState.Failed(UpdateStep.Check, release(10200)), updater.state.value)
    }

    @Test
    fun `a saved release newer than the app is offered again after a restart, old downloads are cleaned`() = runTest {
        prefs.check = 5L to release(10200)
        val updater = updater()
        advanceUntilIdle()
        assertEquals(UpdateState.Available(release(10200)), updater.state.value)
        assertEquals(listOf(10100L), cleaned)

        platform.installed = 10200
        val after = updater()
        advanceUntilIdle()
        assertEquals(UpdateState.Idle(5L), after.state.value)
    }

    @Test
    fun `the automatic check runs once a day and prompts once per version`() = runTest {
        latest = { release(10200) }
        val updater = updater()
        updater.checkIfDue()
        advanceUntilIdle()
        assertEquals(1, requests)
        assertEquals(release(10200), updater.prompt.value)

        updater.dismissPrompt()
        advanceUntilIdle()
        assertNull(updater.prompt.value)
        assertEquals(10200L, prefs.dismissedCode)

        clock += day - 1
        updater.checkIfDue()
        advanceUntilIdle()
        assertEquals(1, requests)

        clock += 1
        updater.checkIfDue()
        advanceUntilIdle()
        assertEquals(2, requests)
        assertNull(updater.prompt.value)

        latest = { release(10300) }
        clock += day
        updater.checkIfDue()
        advanceUntilIdle()
        assertEquals(release(10300), updater.prompt.value)
    }

    @Test
    fun `a failed automatic check is quiet and retried after an hour, not on every resume`() = runTest {
        latest = { throw IOException("blocked") }
        val updater = updater()
        updater.checkIfDue()
        advanceUntilIdle()
        assertEquals(UpdateState.Idle(null), updater.state.value)
        updater.checkIfDue()
        advanceUntilIdle()
        assertEquals(1, requests)
        clock += TimeUnit.HOURS.toMillis(1)
        updater.checkIfDue()
        advanceUntilIdle()
        assertEquals(2, requests)
    }

    @Test
    fun `automatic checks default to off when another app keeps this one updated, the switch wins`() = runTest {
        platform.byUpdaterApp = true
        latest = { release(10200) }
        val updater = updater()
        assertFalse(updater.autoCheck.first())
        updater.checkIfDue()
        advanceUntilIdle()
        assertEquals(0, requests)

        updater.setAutoCheck(true)
        advanceUntilIdle()
        assertTrue(updater.autoCheck.first())
        updater.checkIfDue()
        advanceUntilIdle()
        assertEquals(1, requests)
    }

    @Test
    fun `sideloaded installs check automatically by default, and the switch can turn it off`() = runTest {
        val updater = updater()
        assertTrue(updater.autoCheck.first())
        updater.setAutoCheck(false)
        advanceUntilIdle()
        updater.checkIfDue()
        advanceUntilIdle()
        assertEquals(0, requests)
    }

    @Test
    fun `update downloads, verifies and hands the file to the installer`() = runTest {
        latest = { release(10200) }
        val updater = updater()
        updater.checkIfDue()
        advanceUntilIdle()
        updater.update()
        assertNull(updater.prompt.value)
        advanceUntilIdle()
        assertEquals(UpdateState.Installing(release(10200)), updater.state.value)
        assertEquals("10200.apk", platform.installedFiles.single().name)

        updater.onInstallResult(InstallResult.UserAction)
        assertEquals(UpdateState.Installing(release(10200)), updater.state.value)
        updater.onInstallResult(InstallResult.Aborted)
        assertEquals(UpdateState.Available(release(10200)), updater.state.value)
    }

    @Test
    fun `an install the system rejects is a failed install`() = runTest {
        latest = { release(10200) }
        val updater = updater()
        updater.check()
        advanceUntilIdle()
        updater.update()
        advanceUntilIdle()
        updater.onInstallResult(InstallResult.Failed)
        assertEquals(UpdateState.Failed(UpdateStep.Install, release(10200)), updater.state.value)

        platform.installFails = true
        updater.update()
        advanceUntilIdle()
        assertEquals(UpdateState.Failed(UpdateStep.Install, release(10200)), updater.state.value)
    }

    @Test
    fun `a file that fails verification is deleted and never installed`() = runTest {
        latest = { release(10200) }
        platform.verifies = false
        val updater = updater()
        updater.check()
        advanceUntilIdle()
        updater.update()
        advanceUntilIdle()
        assertEquals(UpdateState.Failed(UpdateStep.Verify, release(10200)), updater.state.value)
        assertFalse(File(tmp.root, "10200.apk").exists())
        assertTrue(platform.installedFiles.isEmpty())
    }

    @Test
    fun `download errors and hash mismatches are reported apart`() = runTest {
        latest = { release(10200) }
        val updater = updater()
        updater.check()
        advanceUntilIdle()
        download = { throw IOException("reset") }
        updater.update()
        advanceUntilIdle()
        assertEquals(UpdateState.Failed(UpdateStep.Download, release(10200)), updater.state.value)
        download = { throw UpdateFileException("hash mismatch") }
        updater.update()
        advanceUntilIdle()
        assertEquals(UpdateState.Failed(UpdateStep.Verify, release(10200)), updater.state.value)
        assertTrue(platform.installedFiles.isEmpty())
    }

    @Test
    fun `builds not signed with the release key, or without a configured index, never check`() = runTest {
        latest = { release(10200) }
        platform.signer = OTHER_SIGNER
        val foreign = updater()
        assertFalse(foreign.enabled)
        foreign.check()
        foreign.checkIfDue()
        advanceUntilIdle()
        assertEquals(0, requests)

        platform.signer = SIGNER
        val off = updater(UpdateConfig.Off)
        assertFalse(off.enabled)
        off.check()
        advanceUntilIdle()
        assertEquals(0, requests)
        assertEquals(UpdateState.Idle(null), off.state.value)
    }
}
