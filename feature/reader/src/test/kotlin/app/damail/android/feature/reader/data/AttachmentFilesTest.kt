package app.damail.android.feature.reader.data

import app.damail.android.core.network.DamailException
import app.damail.android.core.network.GateInfo
import app.damail.android.core.network.GateProvider
import app.damail.android.core.network.GateReason
import app.damail.android.core.network.GateSignal
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AttachmentFilesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = MockWebServer()
    private lateinit var cacheRoot: File
    private var now = 1_000_000_000L
    private val saved = mutableListOf<Triple<String, String, Long>>()
    private lateinit var files: AttachmentFiles

    @Before fun setUp() {
        server.start()
        cacheRoot = tmp.newFolder("cache")
        files =
            AttachmentFiles(
                client = OkHttpClient(),
                cacheRoot = { cacheRoot },
                urlFor = { server.url(it) },
                saver = { file, name, mime ->
                    saved += Triple(name, mime, file.length())
                    true
                },
                mimeType = { _, declared -> declared },
                clock = { now },
            )
    }

    @After fun tearDown() = server.close()

    @Test fun `an attachment is downloaded under cache attachments with a safe name`() = runBlocking {
        server.enqueue(MockResponse.Builder().body("pdf-bytes").build())
        val file = files.download(31, 2, "report-Q4.pdf")
        assertEquals("pdf-bytes", file.readText())
        assertEquals(File(cacheRoot, "attachments/31-2/report-Q4.pdf").canonicalPath, file.canonicalPath)
        assertEquals("/api/v1/messages/31/attachments/2", server.takeRequest().url.encodedPath)
    }

    @Test fun `a second request for the same file is served from disk`() = runBlocking {
        server.enqueue(MockResponse.Builder().body("once").build())
        val first = files.download(1, 0, "a.txt")
        val second = files.download(1, 0, "a.txt")
        assertEquals(first, second)
        assertEquals(1, server.requestCount)
    }

    @Test fun `hostile file names cannot leave the attachment directory`() = runBlocking {
        server.enqueue(MockResponse.Builder().body("x").build())
        val file = files.download(1, 0, "../../../etc/passwd")
        val root = File(cacheRoot, "attachments").canonicalPath + File.separator
        assertTrue(file.canonicalPath.startsWith(root))
        assertFalse("/" in file.name)
    }

    @Test fun `a server error leaves nothing behind and maps to an http failure`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(404).body("""{"error":"not found"}""").build())
        try {
            files.download(1, 0, "a.txt")
            fail("expected a failure")
        } catch (e: DamailException.Http) {
            assertEquals(404, e.status)
        }
        assertEquals(emptyList<String>(), File(cacheRoot, "attachments/1-0").list()?.toList().orEmpty())
    }

    @Test fun `an expired session is reported as such`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(401).build())
        try {
            files.download(1, 0, "a.txt")
            fail("expected a failure")
        } catch (e: DamailException.Unauthorized) {
            // expected
        }
    }

    @Test fun `an access gate in front of the server is reported as a gate, not a network failure`() = runBlocking {
        val gate = GateInfo(GateReason.SignInRequired, GateProvider.Cloudflare, "team.example.com")
        val gated =
            AttachmentFiles(
                client = OkHttpClient.Builder().addNetworkInterceptor { throw GateSignal(gate) }.build(),
                cacheRoot = { cacheRoot },
                urlFor = { server.url(it) },
                saver = { _, _, _ -> true },
                mimeType = { _, declared -> declared },
                clock = { now },
            )
        server.enqueue(MockResponse.Builder().body("never read").build())
        try {
            gated.download(1, 0, "a.txt")
            fail("expected a failure")
        } catch (e: DamailException.Gated) {
            assertEquals(gate, e.info)
        }
        assertEquals(emptyList<String>(), File(cacheRoot, "attachments/1-0").list()?.toList().orEmpty())
    }

    @Test fun `the original source downloads as an eml`() = runBlocking {
        server.enqueue(MockResponse.Builder().body("Subject: x").build())
        val eml = files.downloadSource(8)
        assertEquals("message-8.eml", eml.name)
        assertEquals("/api/v1/messages/8/raw", server.takeRequest().url.encodedPath)
    }

    @Test fun `old downloads are trimmed, recent ones stay`() = runBlocking {
        server.enqueue(MockResponse.Builder().body("old").build())
        server.enqueue(MockResponse.Builder().body("new").build())
        val old = files.download(1, 0, "old.txt")
        old.parentFile!!.setLastModified(now - 3 * AttachmentFiles.DAY_MILLIS)
        val recent = files.download(2, 0, "new.txt")
        recent.parentFile!!.setLastModified(now - 1_000)
        files.trim()
        assertFalse(old.exists())
        assertTrue(recent.exists())
    }

    @Test fun `saving passes the display name and type to the platform saver`() = runBlocking {
        server.enqueue(MockResponse.Builder().body("12345").build())
        val file = files.download(1, 0, "photo.png")
        assertTrue(files.saveToDownloads(file, "image/png"))
        assertEquals(Triple("photo.png", "image/png", 5L), saved.single())
    }

    @Test fun `file names are cleaned`() {
        assertEquals("a_b.txt", AttachmentFiles.safeName("a/b.txt", "x"))
        assertEquals("_.._etc_passwd", AttachmentFiles.safeName("../../etc/passwd", "x"))
        assertEquals("x", AttachmentFiles.safeName("   ", "x"))
        assertEquals("x", AttachmentFiles.safeName(null, "x"))
        assertEquals("x", AttachmentFiles.safeName("...", "x"))
        assertEquals("hidden", AttachmentFiles.safeName(".hidden", "x"))
        assertEquals("a_b_c.txt", AttachmentFiles.safeName("a:b*c.txt", "x"))
        assertEquals("tab_here.txt", AttachmentFiles.safeName("tab\there.txt", "x"))
        val long = "n".repeat(300) + ".pdf"
        val cleaned = AttachmentFiles.safeName(long, "x")
        assertEquals(100, cleaned.length)
        assertTrue(cleaned.endsWith(".pdf"))
        assertEquals("报告 2026.pdf", AttachmentFiles.safeName("报告 2026.pdf", "x"))
    }
}
