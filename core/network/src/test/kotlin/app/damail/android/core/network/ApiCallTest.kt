package app.damail.android.core.network

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.MediaType.Companion.toMediaType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.GET

class ApiCallTest {
    private interface Api {
        @GET("x")
        suspend fun get(): Map<String, String>
    }

    private val server = MockWebServer()
    private lateinit var api: Api

    @Before
    fun setUp() {
        server.start()
        api = Retrofit
            .Builder()
            .baseUrl(server.url("/"))
            .addConverterFactory(DamailJson.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(Api::class.java)
    }

    @After
    fun tearDown() = server.close()

    private suspend inline fun <reified T : Throwable> failure(): T {
        try {
            apiCall { api.get() }
        } catch (e: Throwable) {
            if (e is T) return e
            throw AssertionError("expected ${T::class.simpleName}, got $e")
        }
        fail("no exception")
        error("unreachable")
    }

    @Test
    fun `401 keeps the server's localized message`() = runTest {
        server.enqueue(MockResponse.Builder().code(401).body("""{"error":"用户名或密码错误"}""").build())
        assertEquals("用户名或密码错误", failure<DamailException.Unauthorized>().message)
    }

    @Test
    fun `bare 401 has no message`() = runTest {
        server.enqueue(MockResponse.Builder().code(401).body("""{"error":"unauthorized"}""").build())
        assertNull(failure<DamailException.Unauthorized>().message)
    }

    @Test
    fun `other errors map to Http with status and text`() = runTest {
        server.enqueue(MockResponse.Builder().code(429).body("""{"error":"too many"}""").build())
        val e = failure<DamailException.Http>()
        assertEquals(429, e.status)
        assertEquals("too many", e.message)
    }
}
