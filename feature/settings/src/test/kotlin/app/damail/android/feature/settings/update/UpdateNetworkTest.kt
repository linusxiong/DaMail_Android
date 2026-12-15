package app.damail.android.feature.settings.update

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** The updater's HTTP: index request and parsing, verified download, cache reuse and cleanup, against a MockWebServer. */
class UpdateNetworkTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var dir: File

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        dir = File(tmp.root, "updates")
    }

    @After
    fun tearDown() = server.close()

    private fun network() = UpdateNetwork(
        config = UpdateConfig(server.url("/repo/index-v2.json").toString(), SIGNER),
        packageName = PKG,
        sdkInt = 36,
        userAgent = "DaMail-Android/test",
        dir = dir,
    )

    private val apk = ByteArray(300_000) { (it % 251).toByte() }
    private val apkSha = MessageDigest.getInstance("SHA-256").digest(apk).toHex()

    private fun release(sha: String = apkSha, size: Long = apk.size.toLong()) = AppRelease(
        versionName = "1.2.0",
        versionCode = 10200,
        apkUrl = server.url("/repo/${PKG}_10200.apk").toString(),
        size = size,
        sha256 = sha,
    )

    @Test
    fun `reads the index with our user agent and resolves the APK on the same server`() = runTest {
        server.enqueue(MockResponse.Builder().body(indexJson(versionJson(10200))).build())
        val release = network().latest()!!
        val request = server.takeRequest()
        assertEquals("/repo/index-v2.json", request.url.encodedPath)
        assertEquals("DaMail-Android/test", request.headers["User-Agent"])
        assertNull(request.headers["Cookie"])
        assertEquals(server.url("/repo/${PKG}_10200.apk").toString(), release.apkUrl)
    }

    @Test
    fun `no index is no release, server errors and garbage are errors`() = runTest {
        server.enqueue(MockResponse.Builder().code(404).build())
        assertNull(network().latest())
        server.enqueue(MockResponse.Builder().code(503).build())
        assertThrows { network().latest() }
        server.enqueue(MockResponse.Builder().body("<html>not json</html>").build())
        assertThrows { network().latest() }
        server.enqueue(MockResponse.Builder().body("x".repeat((UpdateIndex.MAX_BYTES + 10).toInt())).build())
        assertThrows { network().latest() }
    }

    @Test
    fun `downloads with progress into a verified file`() = runTest {
        server.enqueue(MockResponse.Builder().body(Buffer().write(apk)).build())
        val progress = ArrayList<Float>()
        val file = network().download(release()) { progress += it }
        assertEquals("10200.apk", file.name)
        assertTrue(apk.contentEquals(file.readBytes()))
        assertEquals(1f, progress.last())
        assertTrue(progress.zipWithNext().all { (a, b) -> a <= b })
        assertFalse(File(dir, "10200.apk.part").exists())

        // Same version again: the verified file is reused without a request.
        val again = network().download(release()) { }
        assertEquals(file, again)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `a file whose hash or size differs from the index is rejected and removed`() = runTest {
        server.enqueue(MockResponse.Builder().body(Buffer().write(apk)).build())
        assertThrowsFile { network().download(release(sha = "0".repeat(64))) { } }
        server.enqueue(MockResponse.Builder().body(Buffer().write(apk)).build())
        assertThrowsFile { network().download(release(size = apk.size - 1L)) { } }
        server.enqueue(MockResponse.Builder().body(Buffer().write(apk)).build())
        assertThrowsFile { network().download(release(size = apk.size + 1L)) { } }
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `cleaning drops installed versions and leftovers, keeps a newer download`() {
        dir.mkdirs()
        listOf("10100.apk", "10200.apk", "10300.apk", "10300.apk.part", "junk").forEach { File(dir, it).writeText("x") }
        network().clean(installedVersionCode = 10200)
        assertEquals(listOf("10300.apk"), dir.list()!!.sorted())
    }

    private suspend fun assertThrows(block: suspend () -> Unit) {
        try {
            block()
            fail("expected an IOException")
        } catch (_: IOException) {
        }
    }

    private suspend fun assertThrowsFile(block: suspend () -> Unit) {
        try {
            block()
            fail("expected an UpdateFileException")
        } catch (_: UpdateFileException) {
        }
    }
}
