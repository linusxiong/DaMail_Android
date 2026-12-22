package app.damail.android.feature.people

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import app.damail.android.core.model.SubscriptionFilter
import app.damail.android.core.network.DamailException
import app.damail.android.core.network.api.PeopleApi
import app.damail.android.feature.people.subscriptions.SubscriptionSort
import app.damail.android.feature.people.subscriptions.SubscriptionSortField
import app.damail.android.feature.people.subscriptions.SubscriptionsEvent
import app.damail.android.feature.people.subscriptions.SubscriptionsRepository
import app.damail.android.feature.people.subscriptions.SubscriptionsUiState
import app.damail.android.feature.people.subscriptions.SubscriptionsViewModel
import app.damail.android.feature.people.subscriptions.hostOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class SubscriptionsViewModelTest {
    @get:Rule val models = ViewModelRule()

    private fun viewModel(server: TestServer, pageSize: Int = 50) = models.track(
        SubscriptionsViewModel(SubscriptionsRepository(server.api<PeopleApi>(), server.cache, UnconfinedTestDispatcher()), pageSize),
    )

    private suspend fun ReceiveTurbine<SubscriptionsUiState>.until(predicate: (SubscriptionsUiState) -> Boolean): SubscriptionsUiState {
        var state = awaitItem()
        while (!predicate(state)) state = awaitItem()
        return state
    }

    private fun serve(server: TestServer, vararg rows: String, total: Int = rows.size) {
        server.get("/api/v1/subscriptions", Fixtures.subscriptions(total, all = total, rarely = 1, done = 0, rows = rows))
    }

    @Test
    fun showsRowsAndTheCountsOfEveryFilter() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            serve(server, Fixtures.subscription(1), Fixtures.subscription(2))
            viewModel(server).state.test(timeout = 10.seconds) {
                val state = until { it.items != null && !it.refreshing }
                assertEquals(listOf("1", "2"), state.items?.map { it.latestMessageId.toString() })
                assertEquals(2, state.counts.all)
                assertEquals(1, state.counts.ignored)
                val request = server.requestsTo("GET", "/api/v1/subscriptions").single()
                assertEquals("all", request.url.queryParameter("filter"))
                assertEquals("1", request.url.queryParameter("page"))
                assertEquals("90", request.url.queryParameter("days"))
                assertEquals(setOf("subscriptions:all"), server.dao.keys())
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun filterChangeRequestsThatFilterAndKeepsCountsMeanwhile() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            serve(server, Fixtures.subscription(1))
            val vm = viewModel(server)
            vm.state.test(timeout = 10.seconds) {
                until { it.items != null && !it.refreshing }
                vm.selectFilter(SubscriptionFilter.Ignored)
                val state = until { it.filter == SubscriptionFilter.Ignored && !it.refreshing && it.items != null }
                assertEquals(1, state.counts.ignored)
                assertEquals("ignored", server.requestsTo("GET", "/api/v1/subscriptions").last().url.queryParameter("filter"))
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun theOldRowsStayUntilTheNewOnesArrive() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            serve(server, Fixtures.subscription(1))
            val vm = viewModel(server)
            vm.state.test(timeout = 10.seconds) {
                until { it.items != null && !it.refreshing }
                vm.selectFilter(SubscriptionFilter.Ignored)
                val state = until { it.filter == SubscriptionFilter.Ignored }
                assertEquals(1, state.items?.size)
                assertEquals(SubscriptionFilter.All, state.shown.first)
                until { it.shown.first == SubscriptionFilter.Ignored && it.items != null }
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun theDefaultOrderIsCachedAndAnotherOrderIsRequestedButNotCached() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            serve(server, Fixtures.subscription(1), Fixtures.subscription(2))
            val vm = viewModel(server)
            vm.state.test(timeout = 10.seconds) {
                until { it.items != null && !it.refreshing }
                val first = server.requestsTo("GET", "/api/v1/subscriptions").single()
                assertEquals("count", first.url.queryParameter("sort"))
                assertEquals("desc", first.url.queryParameter("order"))

                vm.selectSort(SubscriptionSort(SubscriptionSortField.OpenRate, descending = false))
                val state = until { it.sort.field == SubscriptionSortField.OpenRate && !it.refreshing && it.items != null }
                assertEquals(false, state.sort.descending)
                val request = server.requestsTo("GET", "/api/v1/subscriptions").last()
                assertEquals("openRate", request.url.queryParameter("sort"))
                assertEquals("asc", request.url.queryParameter("order"))
                assertEquals("1", request.url.queryParameter("page"))

                // Pages after the first and a filter change keep the chosen order.
                vm.selectFilter(SubscriptionFilter.Ignored)
                until { it.filter == SubscriptionFilter.Ignored && !it.refreshing && it.items != null }
                assertEquals("openRate", server.requestsTo("GET", "/api/v1/subscriptions").last().url.queryParameter("sort"))
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun loadMoreFetchesTheNextPageNumber() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            server.respondWith("GET", "/api/v1/subscriptions") { request ->
                if (request.url.queryParameter("page") == "1") {
                    Fixtures.subscriptions(3, rows = arrayOf(Fixtures.subscription(1), Fixtures.subscription(2)))
                } else {
                    Fixtures.subscriptions(3, rows = arrayOf(Fixtures.subscription(3)))
                }
            }
            val vm = viewModel(server, pageSize = 2)
            vm.state.test(timeout = 10.seconds) {
                var state = until { it.items?.size == 2 && !it.refreshing }
                assertTrue(state.hasMore)
                vm.loadMore()
                state = until { it.items?.size == 3 && !it.loadingMore }
                assertTrue(!state.hasMore)
                vm.loadMore()
                assertEquals(listOf("1", "2"), server.requestsTo("GET", "/api/v1/subscriptions").map { it.url.queryParameter("page") })
                assertEquals("2", server.requests.last().url.queryParameter("pageSize"))
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun oneClickUnsubscribeNeedsConfirmationThenReportsDoneAndReloads() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            serve(server, Fixtures.subscription(42))
            server.respond("POST", "/api/v1/messages/42/unsubscribe", """{"method":"one-click","status":"done","message":"Unsubscribed"}""")
            val vm = viewModel(server)
            vm.state.test(timeout = 10.seconds) {
                var state = until { it.items != null && !it.refreshing }
                val row = state.items!!.single()

                vm.askUnsubscribe(row)
                state = until { it.confirming != null }
                assertEquals("list-42", state.confirming?.listKey)
                assertTrue("nothing is sent before confirming", server.requestsTo("POST", "/api/v1/messages/42/unsubscribe").isEmpty())

                serve(
                    server,
                    Fixtures.subscription(42, unsubscribed = """{"method":"one-click","status":"done","at":"2026-12-14T09:00:00.000Z"}"""),
                )
                vm.events.test(timeout = 10.seconds) {
                    vm.confirmUnsubscribe()
                    assertEquals(SubscriptionsEvent.Done("Unsubscribed"), awaitItem())
                }
                state = until { it.items?.single()?.isUnsubscribed == true && it.working.isEmpty() }
                assertNull(state.confirming)
                assertEquals("1", server.requestsTo("POST", "/api/v1/messages/42/unsubscribe").single().headers["x-damail"])
                assertEquals(2, server.requestsTo("GET", "/api/v1/subscriptions").size)
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun dismissingTheConfirmationSendsNothing() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            serve(server, Fixtures.subscription(1))
            val vm = viewModel(server)
            vm.state.test(timeout = 10.seconds) {
                val state = until { it.items != null && !it.refreshing }
                vm.askUnsubscribe(state.items!!.single())
                until { it.confirming != null }
                vm.dismissConfirm()
                until { it.confirming == null }
                vm.confirmUnsubscribe() // nothing pending
                assertTrue(server.requestsTo("POST", "/api/v1/messages/1/unsubscribe").isEmpty())
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun alreadyUnsubscribedRowsCannotBeConfirmedAgain() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            serve(server, Fixtures.subscription(5, unsubscribed = """{"method":"one-click","status":"done","at":"x"}"""))
            val vm = viewModel(server)
            vm.state.test(timeout = 10.seconds) {
                val state = until { it.items != null && !it.refreshing }
                vm.askUnsubscribe(state.items!!.single())
                assertNull(vm.state.value.confirming)
                // A failed attempt does not count as unsubscribed and can be retried.
                serve(server, Fixtures.subscription(6, unsubscribed = """{"method":"one-click","status":"failed","at":"x"}"""))
                vm.retry()
                val retried = until { it.items?.firstOrNull()?.latestMessageId == 6L && !it.refreshing }
                vm.askUnsubscribe(retried.items!!.single())
                until { it.confirming != null }
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun noResponseInTimeIsReportedAsUnconfirmed() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            serve(server, Fixtures.subscription(7))
            server.respond(
                "POST",
                "/api/v1/messages/7/unsubscribe",
                """{"method":"one-click","status":"unconfirmed","message":"The sender did not respond in time"}""",
            )
            val vm = viewModel(server)
            vm.state.test(timeout = 10.seconds) {
                val state = until { it.items != null && !it.refreshing }
                vm.askUnsubscribe(state.items!!.single())
                vm.events.test(timeout = 10.seconds) {
                    vm.confirmUnsubscribe()
                    assertEquals(SubscriptionsEvent.Unconfirmed("The sender did not respond in time"), awaitItem())
                }
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun webPageUnsubscribeOpensTheLinkFirstThenRecordsIt() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            serve(server, Fixtures.subscription(8, method = "link", url = "https://news.example.com/leave"))
            server.respond(
                "POST",
                "/api/v1/messages/8/unsubscribe",
                """{"method":"link","status":"opened","message":"Opened","url":"https://news.example.com/leave"}""",
            )
            val vm = viewModel(server)
            vm.state.test(timeout = 10.seconds) {
                val state = until { it.items != null && !it.refreshing }
                vm.askUnsubscribe(state.items!!.single())
                vm.events.test(timeout = 10.seconds) {
                    vm.confirmUnsubscribe()
                    assertEquals(SubscriptionsEvent.OpenPage("https://news.example.com/leave"), awaitItem())
                    // The page is opened once even though the server repeats the address.
                    expectNoEvents()
                }
                // An older state (working still empty, before the request) must not end the wait: the request has to be recorded too.
                until { it.working.isEmpty() && server.requestsTo("POST", "/api/v1/messages/8/unsubscribe").isNotEmpty() }
                assertEquals(1, server.requestsTo("POST", "/api/v1/messages/8/unsubscribe").size)
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun mailUnsubscribeReportsTheQueuedDraft() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            serve(server, Fixtures.subscription(9, method = "mailto"))
            server.respond(
                "POST",
                "/api/v1/messages/9/unsubscribe",
                """{"method":"mailto","status":"done","message":"Sent an unsubscribe email","draftId":77}""",
            )
            val vm = viewModel(server)
            vm.state.test(timeout = 10.seconds) {
                val state = until { it.items != null && !it.refreshing }
                vm.askUnsubscribe(state.items!!.single())
                vm.events.test(timeout = 10.seconds) {
                    vm.confirmUnsubscribe()
                    assertEquals(SubscriptionsEvent.MailQueued("Sent an unsubscribe email", 77L), awaitItem())
                }
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun aFailedUnsubscribeIsReportedAndTheRowIsFreeAgain() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            serve(server, Fixtures.subscription(3))
            server.respond("POST", "/api/v1/messages/3/unsubscribe", """{"error":"One-click unsubscribe failed"}""", code = 400)
            val vm = viewModel(server)
            vm.state.test(timeout = 10.seconds) {
                val state = until { it.items != null && !it.refreshing }
                vm.askUnsubscribe(state.items!!.single())
                vm.events.test(timeout = 10.seconds) {
                    vm.confirmUnsubscribe()
                    val failed = awaitItem() as SubscriptionsEvent.Failed
                    assertEquals("One-click unsubscribe failed", (failed.error as DamailException.Http).message)
                }
                val after = until { it.working.isEmpty() }
                assertTrue(after.items?.single()?.isUnsubscribed == false)
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun hostOfShowsWhereAPageLeads() {
        assertEquals("news.example.com", hostOf("https://news.example.com/leave?id=1"))
        assertNull(hostOf("not a url"))
    }
}
