package app.damail.android.feature.outbox

import app.cash.turbine.test
import app.damail.android.core.data.cache.CacheDao
import app.damail.android.core.data.cache.CacheEntry
import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.data.drafts.DraftRepository
import app.damail.android.core.model.AccountSignature
import app.damail.android.core.model.Address
import app.damail.android.core.model.Draft
import app.damail.android.core.model.DraftCreateRequest
import app.damail.android.core.model.DraftStatus
import app.damail.android.core.model.DraftSummary
import app.damail.android.core.model.Folder
import app.damail.android.core.model.Label
import app.damail.android.core.model.LiveEvent
import app.damail.android.core.model.MailStats
import app.damail.android.core.model.MailThread
import app.damail.android.core.model.RejectRequest
import app.damail.android.core.model.SendRequest
import app.damail.android.core.model.ThreadPage
import app.damail.android.core.network.DamailJson
import app.damail.android.core.network.api.DraftsApi
import app.damail.android.core.network.api.MailApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

@OptIn(ExperimentalCoroutinesApi::class)
class OutboxViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private class Server : DraftsApi {
        var rows = mutableListOf<DraftSummary>()
        val calls = mutableListOf<String>()
        var failList: Throwable? = null
        var failAction: Throwable? = null
        var listCalls = 0

        private fun row(id: Long) = rows.first { it.id == id }

        override suspend fun drafts(status: String?, limit: Int?): List<DraftSummary> {
            listCalls++
            failList?.let { throw it }
            val wanted = status?.split(',').orEmpty()
            return rows.filter { wanted.isEmpty() || it.status.name.lowercase() in wanted }
        }

        private fun summaryToDraft(s: DraftSummary) = Draft(id = s.id, accountId = s.accountId, status = s.status)

        private fun change(id: Long, status: DraftStatus?): Draft {
            failAction?.let { throw it }
            val old = row(id)
            if (status == null) rows.remove(old) else rows[rows.indexOf(old)] = old.copy(status = status)
            return summaryToDraft(old)
        }

        override suspend fun reject(id: Long, body: RejectRequest): Draft {
            calls += "reject $id ${body.reason}"
            return change(id, DraftStatus.Rejected)
        }

        override suspend fun cancel(id: Long): Draft {
            calls += "cancel $id"
            return change(id, DraftStatus.Draft)
        }

        override suspend fun send(id: Long, body: SendRequest): Draft {
            calls += "send $id ${body.revision}"
            return change(id, DraftStatus.Queued)
        }

        override suspend fun delete(id: Long) {
            calls += "delete $id"
            change(id, null)
        }

        override suspend fun draft(id: Long): Draft = error("unused")

        override suspend fun create(body: DraftCreateRequest): Draft = error("unused")

        override suspend fun update(id: Long, body: JsonObject): Draft = error("unused")

        override suspend fun upload(id: Long, file: MultipartBody.Part): Draft = error("unused")

        override suspend fun deleteAttachment(id: Long, index: Int): Draft = error("unused")

        override suspend fun contacts(query: String): List<Address> = emptyList()

        override suspend fun accountSignatures(): List<AccountSignature> = emptyList()
    }

    private class MemoryDao : CacheDao {
        val entries = MutableStateFlow<Map<String, CacheEntry>>(emptyMap())

        override suspend fun get(key: String) = entries.value[key]

        override fun observe(key: String): Flow<CacheEntry?> = entries.map { it[key] }

        override suspend fun put(entry: CacheEntry) {
            entries.value = entries.value + (entry.key to entry)
        }

        override suspend fun delete(key: String) = Unit

        override suspend fun deletePrefix(prefix: String) = Unit

        override suspend fun deleteOlderThan(before: Long) = Unit

        override suspend fun clear() = Unit
    }

    private class NoMail : MailApi {
        override suspend fun accounts() = emptyList<app.damail.android.core.model.AccountSummary>()

        override suspend fun folders(): List<Folder> = emptyList()

        override suspend fun labels(): List<Label> = emptyList()

        override suspend fun stats() = MailStats()

        override suspend fun threads(view: String?, accountId: Long?, folderId: Long?, query: String?, cursor: String?, limit: Int?) =
            ThreadPage()

        override suspend fun thread(threadId: String): MailThread = error("unused")

        override suspend fun categories() = emptyList<app.damail.android.core.model.MailCategory>()
    }

    private fun summary(id: Long, status: DraftStatus, updatedAt: String = "2026-12-14T09:00:00.000Z") =
        DraftSummary(id = id, accountId = 1, accountEmail = "alice@local.test", status = status, updatedAt = updatedAt)

    private fun viewModel(server: Server, dao: MemoryDao = MemoryDao(), events: Flow<LiveEvent> = kotlinx.coroutines.flow.emptyFlow()) =
        OutboxViewModel(DraftRepository(server, NoMail(), JsonCache(dao, DamailJson), conflictRetryDelayMs = 0), events, now = {
            0L
        }, computeDispatcher = dispatcher)

    @Test
    fun `the first answer is grouped into sections`() = runTest(dispatcher) {
        val server = Server().apply { rows = mutableListOf(summary(1, DraftStatus.Pending), summary(2, DraftStatus.Draft)) }
        val vm = viewModel(server)
        advanceUntilIdle()
        val state = vm.state.value
        assertTrue(state.loaded)
        assertFalse(state.refreshing)
        assertEquals(listOf(SectionKind.Pending, SectionKind.Drafts), state.sections.map { it.kind })
    }

    @Test
    fun `cached rows show up before the server answers and an offline start keeps them`() = runTest(dispatcher) {
        val dao = MemoryDao()
        val first = Server().apply { rows = mutableListOf(summary(1, DraftStatus.Draft)) }
        viewModel(first, dao)
        advanceUntilIdle()

        val offline = Server().apply {
            failList =
                HttpException(Response.error<Any>(500, "{}".toResponseBody("application/json".toMediaType())))
        }
        val vm = viewModel(offline, dao)
        advanceUntilIdle()
        assertEquals(listOf(1L), vm.state.value.sections.single().rows.map { it.id })
        assertTrue(vm.state.value.error != null)
    }

    @Test
    fun `a failing first load without cache reports the error`() = runTest(dispatcher) {
        val server = Server().apply {
            failList =
                HttpException(Response.error<Any>(500, "{}".toResponseBody("application/json".toMediaType())))
        }
        val vm = viewModel(server)
        advanceUntilIdle()
        assertTrue(vm.state.value.loaded)
        assertTrue(vm.state.value.sections.isEmpty())
        assertTrue(vm.state.value.error != null)
    }

    @Test
    fun `reject sends the note, then the list is refreshed`() = runTest(dispatcher) {
        val server = Server().apply { rows = mutableListOf(summary(1, DraftStatus.Pending)) }
        val vm = viewModel(server)
        advanceUntilIdle()
        vm.reject(1, "not now")
        assertEquals(setOf(1L), vm.state.value.busy)
        advanceUntilIdle()
        assertEquals("reject 1 not now", server.calls.single())
        assertTrue(vm.state.value.busy.isEmpty())
        assertEquals(listOf(SectionKind.Rejected), vm.state.value.sections.map { it.kind })
    }

    @Test
    fun `cancel retry and delete call their endpoints`() = runTest(dispatcher) {
        val server = Server().apply {
            rows = mutableListOf(summary(1, DraftStatus.Queued), summary(2, DraftStatus.Failed), summary(3, DraftStatus.Draft))
        }
        val vm = viewModel(server)
        advanceUntilIdle()
        vm.cancel(1)
        vm.retry(2)
        vm.delete(3)
        advanceUntilIdle()
        assertEquals(listOf("cancel 1", "send 2 null", "delete 3"), server.calls)
        assertEquals(listOf(SectionKind.Queued, SectionKind.Drafts), vm.state.value.sections.map { it.kind })
        assertEquals(listOf(2L), vm.state.value.sections.first().rows.map { it.id })
    }

    @Test
    fun `a failed action is reported and can be dismissed`() = runTest(dispatcher) {
        val server = Server().apply { rows = mutableListOf(summary(1, DraftStatus.Pending)) }
        val vm = viewModel(server)
        advanceUntilIdle()
        server.failAction =
            HttpException(Response.error<Any>(409, """{"error":"changed"}""".toResponseBody("application/json".toMediaType())))
        vm.reject(1, null)
        advanceUntilIdle()
        assertTrue(vm.state.value.actionError != null)
        assertTrue(vm.state.value.busy.isEmpty())
        vm.dismissError()
        assertEquals(null, vm.state.value.actionError)
    }

    @Test
    fun `draft events refresh the list after a short pause`() = runTest(dispatcher) {
        val events = MutableSharedFlow<LiveEvent>(extraBufferCapacity = 8)
        val server = Server().apply { rows = mutableListOf(summary(1, DraftStatus.Draft)) }
        val vm = viewModel(server, events = events)
        advanceUntilIdle()
        val before = server.listCalls
        server.rows.add(summary(2, DraftStatus.Pending))
        events.tryEmit(LiveEvent.DraftsUpdated(1, 2, "pending"))
        events.tryEmit(LiveEvent.DraftsUpdated(1, 2, "pending"))
        advanceTimeBy(200)
        assertEquals(before, server.listCalls)
        advanceUntilIdle()
        // One refresh for both events: two list requests (active and sent).
        assertEquals(before + 2, server.listCalls)
        vm.state.test {
            assertEquals(listOf(SectionKind.Pending, SectionKind.Drafts), awaitItem().sections.map { it.kind })
        }
    }

    @Test
    fun `other events are ignored`() = runTest(dispatcher) {
        val events = MutableSharedFlow<LiveEvent>(extraBufferCapacity = 8)
        val server = Server().apply { rows = mutableListOf(summary(1, DraftStatus.Draft)) }
        viewModel(server, events = events)
        advanceUntilIdle()
        val before = server.listCalls
        events.tryEmit(LiveEvent.NewMessages(1, 1, 1))
        advanceUntilIdle()
        assertEquals(before, server.listCalls)
    }
}
