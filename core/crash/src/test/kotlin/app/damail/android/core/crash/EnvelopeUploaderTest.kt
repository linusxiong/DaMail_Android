package app.damail.android.core.crash

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnvelopeUploaderTest {
    private val server = MockWebServer().also { it.start() }

    @After
    fun tearDown() = server.close()

    private fun uploader(dsn: String? = "http://0123456789abcdef@${server.hostName}:${server.port}/42") =
        EnvelopeUploader(Dsn.parse(dsn), testConfig, Redactor())

    @Test
    fun `posts one envelope to the project endpoint with the auth header`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body("""{"id":"abc"}""").build())
        val result = uploader().upload(report(id = "d".repeat(32), message = "GET https://mail.example.com/x"))
        assertEquals(UploadResult.Sent("d".repeat(32)), result)

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/42/envelope/", request.url.encodedPath)
        assertEquals(
            "Sentry sentry_version=7, sentry_key=0123456789abcdef, sentry_client=damail-android/0.1.0",
            request.headers["X-Sentry-Auth"],
        )
        assertEquals("application/x-sentry-envelope", request.headers["Content-Type"])
        assertEquals(null, request.headers["Cookie"])
        assertEquals(null, request.headers["Authorization"])
        val body = request.body!!.utf8()
        assertTrue(body.startsWith("""{"event_id":"${"d".repeat(32)}""""))
        // Redacted again on the way out.
        assertTrue(body.contains("GET <url>"))
        assertFalse(body.contains("example.com/x"))
    }

    @Test
    fun `server errors are failures with the status code`() = runTest {
        server.enqueue(MockResponse.Builder().code(429).build())
        assertEquals(
            UploadResult.Failed(429, "Client Error"),
            uploader().upload(report()).let {
                (it as UploadResult.Failed).copy(message = "Client Error")
            },
        )
        server.enqueue(MockResponse.Builder().code(403).body("invalid key").build())
        assertEquals(403, (uploader().upload(report()) as UploadResult.Failed).code)
    }

    @Test
    fun `a connection that cannot be made is a failure, not an exception`() = runTest {
        val dsn = "http://k@${server.hostName}:${server.port}/1"
        server.close()
        val result = uploader(dsn).upload(report())
        assertTrue(result is UploadResult.Failed)
        assertEquals(null, (result as UploadResult.Failed).code)
    }

    @Test
    fun `no dsn means nothing is sent`() = runTest {
        assertEquals(UploadResult.Disabled, uploader(dsn = "").upload(report()))
        assertEquals(0, server.requestCount)
    }
}
