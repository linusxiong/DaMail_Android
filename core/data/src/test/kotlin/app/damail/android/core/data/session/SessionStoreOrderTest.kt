package app.damail.android.core.data.session

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.damail.android.core.network.ServiceToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import okhttp3.Cookie
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Tokens and cookies are saved without waiting; what was saved last has to be what is on disk in the end. */
class SessionStoreOrderTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val files = CoroutineScope(Job() + Dispatchers.Default)
    private val writes = CoroutineScope(Job() + Dispatchers.Default)
    private val store =
        lazy { SessionStore(PreferenceDataStoreFactory.create(scope = files) { File(tmp.root, "s.preferences_pb") }, writes) }

    @After
    fun tearDown() {
        writes.coroutineContext.job.cancel()
        files.coroutineContext.job.cancel()
    }

    private fun token(n: Int) = ServiceToken("https://mail.example.com", "id-$n", "secret")

    private fun cookie(n: Int) = Cookie.Builder().name("sid").value("v$n").domain("mail.example.com").build()

    private suspend fun written() = writes.coroutineContext.job.children.toList().joinAll()

    @Test
    fun `the last token and the last cookies win`() = runBlocking {
        repeat(40) { round ->
            repeat(8) {
                store.value.saveToken(token(it))
                store.value.save(listOf(cookie(it)))
            }
            written()
            assertEquals("round $round", "id-7", store.value.loadToken()?.clientId)
            assertEquals("round $round", "v7", store.value.load().single().value)
        }
    }

    @Test
    fun `signing out also drops what was still being saved`() = runBlocking {
        repeat(40) { round ->
            repeat(8) { store.value.saveToken(token(it)) }
            store.value.clearSession()
            written()
            assertNull("round $round", store.value.loadToken())
        }
    }
}
