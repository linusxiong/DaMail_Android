package app.damail.android.feature.people

import app.cash.turbine.test
import app.damail.android.core.network.DamailException
import app.damail.android.core.network.api.PeopleApi
import app.damail.android.feature.people.contacts.ContactSort
import app.damail.android.feature.people.contacts.ContactsEvent
import app.damail.android.feature.people.contacts.ContactsRepository
import app.damail.android.feature.people.contacts.ContactsUiState
import app.damail.android.feature.people.contacts.ContactsViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class ContactsViewModelTest {
    @get:Rule val models = ViewModelRule()

    private fun viewModel(server: TestServer, pageSize: Int = 50) = models.track(
        ContactsViewModel(
            ContactsRepository(server.api<PeopleApi>(), server.cache, UnconfinedTestDispatcher()),
            searchDebounceMillis = 0,
            pageSize = pageSize,
        ),
    )

    private suspend fun app.cash.turbine.ReceiveTurbine<ContactsUiState>.until(predicate: (ContactsUiState) -> Boolean): ContactsUiState {
        var state = awaitItem()
        while (!predicate(state)) state = awaitItem()
        return state
    }

    private fun basicServer(server: TestServer) {
        server.get("/api/admin/ignored-senders", "[]")
        server.get(
            "/api/admin/contacts",
            Fixtures.contacts(2, Fixtures.contact("ann@example.com", "Ann", received = 7), Fixtures.contact("bo@example.com")),
        )
    }

    @Test
    fun showsTheFirstPageAndCachesIt() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            basicServer(server)
            viewModel(server).state.test(timeout = 10.seconds) {
                val state = until { it.contacts != null && !it.refreshing }
                assertEquals(listOf("ann@example.com", "bo@example.com"), state.contacts?.map { it.address })
                assertEquals(2, state.total)
                assertTrue(!state.hasMore)
                assertTrue("contacts" in server.dao.keys())
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun theCachedListShowsWhileTheNetworkFails() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            basicServer(server)
            ContactsRepository(
                server.api<PeopleApi>(),
                server.cache,
                UnconfinedTestDispatcher(),
            ).load(app.damail.android.feature.people.contacts.ContactQuery(), 0)
            server.get("/api/admin/contacts", """{"error":"down"}""", code = 500)

            viewModel(server).state.test(timeout = 10.seconds) {
                val state = until { it.error != null && !it.refreshing }
                assertEquals(2, state.contacts?.size)
                assertEquals("down", state.error?.message)
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun failureWithoutACacheShowsTheError() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            server.get("/api/admin/ignored-senders", "[]")
            server.get("/api/admin/contacts", """{"error":"nope"}""", code = 500)
            viewModel(server).state.test(timeout = 10.seconds) {
                val state = until { it.error != null }
                assertNull(state.contacts)
                assertTrue(!state.loading)
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun searchReplacesTheListWithServerResults() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            basicServer(server)
            server.respondWith("GET", "/api/admin/contacts") { request ->
                if (request.url.queryParameter("q") ==
                    "ann"
                ) {
                    Fixtures.contacts(1, Fixtures.contact("ann@example.com"))
                } else {
                    Fixtures.contacts(2, Fixtures.contact("ann@example.com"), Fixtures.contact("bo@example.com"))
                }
            }
            val vm = viewModel(server)
            vm.state.test(timeout = 10.seconds) {
                until { it.contacts?.size == 2 && !it.refreshing }

                vm.search("ann")
                val state = until { it.query.text == "ann" && it.contacts?.size == 1 && !it.refreshing }
                assertEquals(1, state.total)
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun switchingViewReloadsWithTheNewSortAndFilter() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            basicServer(server)
            val vm = viewModel(server)
            vm.state.test(timeout = 10.seconds) {
                until { it.contacts != null && !it.refreshing }
                vm.select(ContactSort.Recent, ignoredOnly = true)
                until { it.query.ignoredOnly && !it.refreshing && it.contacts != null }
                val last = server.requestsTo("GET", "/api/admin/contacts").last()
                assertEquals("recent", last.url.queryParameter("sort"))
                assertEquals("1", last.url.queryParameter("ignored"))
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun theOldRowsStayUntilTheNewOnesArrive() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            basicServer(server)
            val vm = viewModel(server)
            vm.state.test(timeout = 10.seconds) {
                until { it.contacts != null && !it.refreshing }
                vm.select(ContactSort.Recent, ignoredOnly = false)
                val state = until { it.query.sort == ContactSort.Recent }
                assertEquals(2, state.contacts?.size)
                assertEquals(ContactSort.Count, state.shown.sort)
                until { it.shown.sort == ContactSort.Recent && it.contacts != null }
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun loadMoreAppendsTheNextOffsetAndStopsAtTheTotal() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            server.get("/api/admin/ignored-senders", "[]")
            server.respondWith("GET", "/api/admin/contacts") { request ->
                when (request.url.queryParameter("offset")) {
                    "0" -> Fixtures.contacts(3, Fixtures.contact("a@example.com"), Fixtures.contact("b@example.com"))
                    else -> Fixtures.contacts(3, Fixtures.contact("c@example.com"))
                }
            }
            val vm = viewModel(server, pageSize = 2)
            vm.state.test(timeout = 10.seconds) {
                var state = until { it.contacts?.size == 2 && !it.refreshing }
                assertTrue(state.hasMore)

                vm.loadMore()
                state = until { it.contacts?.size == 3 && !it.loadingMore }
                assertEquals(listOf("a@example.com", "b@example.com", "c@example.com"), state.contacts?.map { it.address })
                assertTrue(!state.hasMore)

                vm.loadMore() // nothing left: no request
                assertEquals(listOf("0", "2"), server.requestsTo("GET", "/api/admin/contacts").map { it.url.queryParameter("offset") })
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun ignoringAContactMarksItAndReportsWhatWasRemoved() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            basicServer(server)
            server.respond("POST", "/api/admin/ignored-senders", """{"pattern":"ann@example.com","removedInsights":3}""")
            val vm = viewModel(server)
            vm.state.test(timeout = 10.seconds) {
                until { it.contacts != null && !it.refreshing }
                vm.events.test(timeout = 10.seconds) {
                    vm.setIgnored("ann@example.com", true)
                    assertEquals(ContactsEvent.Ignored("ann@example.com", 3), awaitItem())
                }
                val state = until { it.contacts?.first()?.ignored == true && !it.busy }
                assertEquals(setOf("ann@example.com"), state.ignorePatterns)
                assertTrue(state.contacts!![1].ignored.not())
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun anIgnoreListRequestedBeforeAChangeDoesNotUndoIt() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            basicServer(server)
            val changed = CountDownLatch(1)
            val requests = AtomicInteger()
            server.respondWith("GET", "/api/admin/ignored-senders") {
                val old = """{"pattern":"old@example.com","createdAt":"2026-12-01T00:00:00.000Z"}"""
                if (requests.getAndIncrement() == 0) {
                    // Answered from the state before the change, delivered after it.
                    changed.await(10, TimeUnit.SECONDS)
                    "[$old]"
                } else {
                    """[$old,{"pattern":"ann@example.com","createdAt":"2026-12-02T00:00:00.000Z"}]"""
                }
            }
            server.respond("POST", "/api/admin/ignored-senders", """{"pattern":"ann@example.com","removedInsights":0}""")
            val vm = viewModel(server)
            vm.state.test(timeout = 10.seconds) {
                until { it.contacts != null && !it.refreshing }
                vm.setIgnored("ann@example.com", true)
                until { it.ignorePatterns == setOf("ann@example.com") }
                changed.countDown()
                until { it.ignorePatterns == setOf("old@example.com", "ann@example.com") }
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun unignoringADomainEntryReloadsTheList() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            server.get("/api/admin/ignored-senders", """[{"pattern":"@example.com","createdAt":"2026-12-01T00:00:00.000Z"}]""")
            server.get("/api/admin/contacts", Fixtures.contacts(1, Fixtures.contact("ann@example.com", ignored = true)))
            server.respond("DELETE", "/api/admin/ignored-senders/@example.com", """{"pattern":"@example.com"}""")
            val vm = viewModel(server)
            vm.state.test(timeout = 10.seconds) {
                until { it.contacts != null && it.ignorePatterns.isNotEmpty() && !it.refreshing }
                server.get("/api/admin/contacts", Fixtures.contacts(1, Fixtures.contact("ann@example.com", ignored = false)))

                vm.setIgnored("ann@example.com", false)
                val state = until { it.contacts?.first()?.ignored == false }

                // The domain entry (not the address) was removed, and the list was fetched again.
                assertEquals(1, server.requestsTo("DELETE", "/api/admin/ignored-senders/@example.com").size)
                assertTrue(state.ignorePatterns.isEmpty())
                assertEquals(2, server.requestsTo("GET", "/api/admin/contacts").size)
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun unignoringInTheIgnoredListRemovesTheRow() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            server.get("/api/admin/ignored-senders", """[{"pattern":"ann@example.com","createdAt":"x"}]""")
            server.get(
                "/api/admin/contacts",
                Fixtures.contacts(
                    2,
                    Fixtures.contact("ann@example.com", ignored = true),
                    Fixtures.contact("bo@example.com", ignored = true),
                ),
            )
            server.respond("DELETE", "/api/admin/ignored-senders/ann@example.com", """{"pattern":"ann@example.com"}""")
            val vm = viewModel(server)
            vm.state.test(timeout = 10.seconds) {
                until { it.contacts?.size == 2 && !it.refreshing && it.ignorePatterns.isNotEmpty() }
                vm.select(ContactSort.Count, ignoredOnly = true)
                until { it.query.ignoredOnly && it.contacts?.size == 2 && !it.refreshing }

                vm.setIgnored("ann@example.com", false)
                val state = until { it.contacts?.size == 1 }
                assertEquals(listOf("bo@example.com"), state.contacts?.map { it.address })
                assertEquals(1, state.total)
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun savingANicknameUpdatesTheRowAndAFailureIsReported() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            basicServer(server)
            server.respond("PUT", "/api/admin/contacts/ann@example.com/alias", """{"address":"ann@example.com","alias":"Aunt"}""")
            val vm = viewModel(server)
            vm.state.test(timeout = 10.seconds) {
                until { it.contacts != null && !it.refreshing }

                vm.saveAlias("ann@example.com", "Aunt")
                val state = until { it.contacts?.first()?.alias == "Aunt" && !it.busy }
                assertEquals("Aunt", state.contacts?.first()?.displayName)

                server.respond("PUT", "/api/admin/contacts/bo@example.com/alias", """{"error":"Invalid email address"}""", code = 400)
                vm.events.test(timeout = 10.seconds) {
                    vm.saveAlias("bo@example.com", "B")
                    val event = awaitItem() as ContactsEvent.Failed
                    assertEquals("Invalid email address", (event.error as DamailException.Http).message)
                }
                cancelAndIgnoreRemainingEvents()
            }
        }
    }
}
