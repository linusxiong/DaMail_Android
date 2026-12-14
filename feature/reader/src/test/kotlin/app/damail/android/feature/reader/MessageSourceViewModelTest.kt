package app.damail.android.feature.reader

import app.damail.android.core.network.DamailException
import app.damail.android.feature.reader.data.AttachmentRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class MessageSourceViewModelTest {
    @get:Rule val tmp = TemporaryFolder()
    private val dispatcher = StandardTestDispatcher()
    private val files = FakeFiles()

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
        files.dir = tmp.newFolder()
    }

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `the source is split into lines`() = runTest(dispatcher) {
        val vm = MessageSourceViewModel(files, 5, dispatcher)
        advanceUntilIdle()
        assertFalse(vm.state.value.loading)
        assertEquals(listOf("Subject: x", "", "body", ""), vm.state.value.lines)
        assertFalse(vm.state.value.truncated)
    }

    @Test fun `a long source is cut at the display limit`() = runTest(dispatcher) {
        val big =
            object : AttachmentRepository by files {
                override suspend fun downloadSource(messageId: Long): File = File(files.dir, "big.eml").also {
                    it.writeText("a".repeat(300 * 1024))
                }
            }
        val vm = MessageSourceViewModel(big, 5, dispatcher)
        advanceUntilIdle()
        assertTrue(vm.state.value.truncated)
        assertEquals(256 * 1024, vm.state.value.lines.sumOf { it.length })
    }

    @Test fun `a failed download shows the error and can be retried`() = runTest(dispatcher) {
        var fail = true
        val flaky =
            object : AttachmentRepository by files {
                override suspend fun downloadSource(messageId: Long): File =
                    if (fail) throw DamailException.Http(404, "gone") else files.downloadSource(messageId)
            }
        val vm = MessageSourceViewModel(flaky, 5, dispatcher)
        advanceUntilIdle()
        assertNotNull(vm.state.value.error)
        fail = false
        vm.load()
        advanceUntilIdle()
        assertNull(vm.state.value.error)
        assertTrue(vm.state.value.lines.isNotEmpty())
    }

    @Test fun `sharing hands out the eml and saving reports the result`() = runTest(dispatcher) {
        val vm = MessageSourceViewModel(files, 5, dispatcher)
        advanceUntilIdle()
        vm.share()
        val action = vm.state.value.fileAction!!
        assertTrue(action.share)
        assertEquals("message/rfc822", action.declaredType)
        vm.consumeFileAction(action.seq)
        assertNull(vm.state.value.fileAction)
        vm.save()
        advanceUntilIdle()
        assertEquals(R.string.reader_saved, vm.state.value.notice?.res)
        assertEquals("message/rfc822", files.saved.single().second)
    }
}
