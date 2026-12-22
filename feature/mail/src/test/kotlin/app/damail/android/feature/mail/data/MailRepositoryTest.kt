package app.damail.android.feature.mail.data

import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.data.settings.DefaultInboxTabs
import app.damail.android.core.data.settings.InboxTabSpec
import app.damail.android.core.model.ThreadAction
import app.damail.android.core.model.ThreadPage
import app.damail.android.core.network.CookiePersistence
import app.damail.android.core.network.DamailException
import app.damail.android.core.network.DamailJson
import app.damail.android.core.network.DamailNetwork
import app.damail.android.core.network.ServerUrlSource
import app.damail.android.core.network.SessionCookieJar
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.feature.mail.FakeCacheDao
import app.damail.android.feature.mail.list.TAB_PRIMARY
import app.damail.android.feature.mail.list.inboxTabs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Cookie
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The repository against a MockWebServer through the real network stack (headers, URL rewriting, JSON). */
class MailRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var dao: FakeCacheDao
    private lateinit var repo: MailRepository
    private val primary = inboxTabs(listOf(InboxTabSpec("ads", "Ads", categories = setOf("marketing"))), emptyList()).first()

    private val threadJson =
        """{"threadId":"t1","latestMessageId":1,"subject":"Hello","snippet":"Hi","from":{"name":"Ann","address":"ann@example.com"},""" +
            """"participants":["Ann"],"lastDate":"2026-12-14T10:00:00.000Z","messageCount":2,"unread":true,"flagged":false,""" +
            """"hasAttachments":false,"hasNeedsReply":false,"hasReplyDismissed":false,"accountIds":[1],"insight":null,"labels":[]}"""
    private val pageJson = """{"items":[$threadJson],"nextCursor":"next-1"}"""

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        dao = FakeCacheDao()
        repo = newRepo(dao)
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun newRepo(dao: FakeCacheDao): MailRepository {
        val network =
            DamailNetwork(
                serverUrl = ServerUrlSource { server.url("/") },
                cookieJar =
                SessionCookieJar(
                    object : CookiePersistence {
                        override fun load(): List<Cookie> = emptyList()

                        override fun save(cookies: List<Cookie>) = Unit
                    },
                ),
                locale = { "zh-CN" },
                userAgent = "test",
            )
        return MailRepository(network.service(), network.service(), JsonCache(dao, DamailJson), io = Dispatchers.Unconfined)
    }

    private fun json(body: String, code: Int = 200) =
        MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()

    private fun route(vararg answers: Pair<String, MockResponse>) {
        val map = answers.toMap()
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    map[request.url.encodedPath] ?: json("""{"error":"unexpected ${request.url.encodedPath}"}""", 404)
            }
    }

    @Test
    fun `thread list request carries the filter, the page size and the locale`() = runBlocking {
        server.enqueue(json(pageJson))
        val page = repo.page(ThreadQuery(view = "starred", accountId = 2, folderId = 5, searches = listOf("from:ann")), cursor = "abc")
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/v1/threads", request.url.encodedPath)
        assertEquals("starred", request.url.queryParameter("view"))
        assertEquals("2", request.url.queryParameter("account"))
        assertEquals("5", request.url.queryParameter("folder"))
        assertEquals("from:ann", request.url.queryParameter("q"))
        assertEquals("abc", request.url.queryParameter("cursor"))
        assertEquals("50", request.url.queryParameter("limit"))
        assertEquals("zh-CN", request.headers["x-damail-locale"])
        assertEquals("t1", page.items.single().threadId)
        assertEquals("next-1", page.nextCursor)
    }

    @Test
    fun `unset filter fields are not sent`() = runBlocking {
        server.enqueue(json(pageJson))
        repo.page(ThreadQuery(view = "inbox"), cursor = null)
        val url = server.takeRequest().url
        assertEquals("inbox", url.queryParameter("view"))
        assertNull(url.queryParameter("account"))
        assertNull(url.queryParameter("folder"))
        assertNull(url.queryParameter("q"))
        assertNull(url.queryParameter("cursor"))
    }

    @Test
    fun `only the first page is cached`() = runBlocking {
        val query = ThreadQuery(view = "inbox")
        assertNull(repo.cachedPage(query))
        server.enqueue(json(pageJson))
        repo.page(query, null)
        assertTrue("threads:inbox:::" in dao.keys)
        assertEquals("t1", repo.cachedPage(query)!!.items.single().threadId)

        server.enqueue(json("""{"items":[],"nextCursor":null}"""))
        repo.page(query, "next-1")
        assertEquals(1, repo.cachedPage(query)!!.items.size)
    }

    @Test
    fun `cache keys follow the documented format`() {
        assertEquals("threads:inbox:::", ThreadQuery(view = "inbox").cacheKey)
        assertEquals("threads::3::", ThreadQuery(accountId = 3).cacheKey)
        assertEquals("threads:all:::category:work", ThreadQuery(view = "all", searches = listOf("category:work")).cacheKey)
        assertEquals("threads:::7:", ThreadQuery(folderId = 7).cacheKey)
    }

    @Test
    fun `batch action posts thread ids and the action with the CSRF header`() = runBlocking {
        server.enqueue(json("""{"updated":2}"""))
        repo.batch(listOf("t1", "t1-copy"), ThreadAction.DismissNeedsReply)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/threads/batch", request.url.encodedPath)
        assertEquals("1", request.headers["x-damail"])
        assertEquals("""{"threadIds":["t1","t1-copy"],"action":"dismiss_needs_reply"}""", request.body!!.utf8())
    }

    @Test
    fun `an empty batch does not call the server`() = runBlocking {
        repo.batch(emptyList(), ThreadAction.Read)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `mark read sends only the scope that is set`() = runBlocking {
        server.enqueue(json("""{"updated":4}"""))
        val updated = repo.markRead(ThreadQuery(view = "all", searches = listOf("category:work")))
        val request = server.takeRequest()
        assertEquals("/api/v1/threads/mark-read", request.url.encodedPath)
        assertEquals("""{"view":"all","q":"category:work"}""", request.body!!.utf8())
        assertEquals(4, updated)
    }

    /** A list without some categories: the endpoint cannot exclude them, so the unread threads are marked one by one. */
    @Test
    fun `mark read of a stripped list marks its unread threads only`() = runBlocking {
        fun row(id: String, category: String?, copies: String = "[]") =
            """{"threadId":"$id","latestMessageId":1,"subject":"s","lastDate":"2026-12-14T10:00:00.000Z","unread":true,""" +
                """"copyThreadIds":$copies,"insight":${category?.let { """{"category":"$it"}""" }}}"""
        server.enqueue(json("""{"items":[${row("t1", null, """["t1-copy"]""")},${row("t2", "marketing")}],"nextCursor":"n"}"""))
        server.enqueue(json("""{"items":[${row("t3", "work")}],"nextCursor":null}"""))
        server.enqueue(json("""{"updated":3}"""))
        assertEquals(3, repo.markRead(MailFilter().toQuery(tab = primary)))
        val first = server.takeRequest().url
        assertEquals("inbox", first.queryParameter("view"))
        assertEquals("is:unread", first.queryParameter("q"))
        assertEquals("n", server.takeRequest().url.queryParameter("cursor"))
        assertEquals("""{"threadIds":["t1","t1-copy","t3"],"action":"read"}""", server.takeRequest().body!!.utf8())
    }

    @Test
    fun `a stripped list is not cached page by page`() = runBlocking {
        server.enqueue(json(pageJson))
        repo.page(MailFilter().toQuery(tab = primary), null)
        assertTrue(dao.keys.isEmpty())
    }

    @Test
    fun `a tab with nothing to look for asks nothing, and marks nothing`() = runBlocking {
        val nothing = MailFilter().toQuery(tab = inboxTabs(listOf(InboxTabSpec("x", "X", labels = setOf(9))), emptyList())[1])
        assertTrue(repo.page(nothing, null).items.isEmpty())
        assertEquals(0, repo.markRead(nothing))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `the newest unread mail tells which tabs have some`() = runBlocking {
        server.enqueue(json(pageJson.replace("next-1", "").replace(""""nextCursor":""""", """"nextCursor":null""")))
        assertEquals(
            setOf(TAB_PRIMARY),
            repo.tabsWithUnread(MailFilter(view = null, accountId = 3), inboxTabs(DefaultInboxTabs, emptyList())),
        )
        val url = server.takeRequest().url
        assertEquals("is:unread", url.queryParameter("q"))
        assertEquals("inbox", url.queryParameter("view")) // with a search the server would look in every folder
        assertEquals("3", url.queryParameter("account"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `moving takes the messages of the folder's mailbox and leaves sent, junk and trashed ones alone`() = runBlocking {
        fun message(id: Int, account: Int, folder: String, use: String?) =
            """{"id":$id,"threadId":"t1","accountId":$account,"folder":"$folder","folderSpecialUse":${use?.let { "\"\\\\$it\"" }},""" +
                """"date":"2026-12-14T10:00:00.000Z"}"""
        val messages =
            listOf(
                message(11, 1, "INBOX", "Inbox"),
                message(12, 1, "Sent", "Sent"),
                message(13, 1, "Projects", null), // there already
                message(14, 1, "Junk", "Junk"),
                message(21, 2, "INBOX", "Inbox"), // the same mail in another mailbox
            )
        route(
            "/api/v1/accounts" to json("""[{"id":1,"name":"Work","email":"work@example.com"}]"""),
            "/api/v1/folders" to json("""[{"id":7,"accountId":1,"path":"Projects","name":"Projects"}]"""),
            "/api/v1/labels" to json("[]"),
            "/api/v1/categories" to json("[]"),
            "/api/v1/stats" to json("{}"),
            "/api/v1/threads/t1" to json("""{"threadId":"t1","subject":"s","messages":[${messages.joinToString(",")}]}"""),
            "/api/v1/messages/batch" to json("""{"moved":1}"""),
        )
        repo.refreshNav()
        repo.move(listOf("t1"), folderId = 7)
        repo.move(listOf("t1"), folderId = 7, within = "\\Junk")
        val posts = List(server.requestCount) { server.takeRequest() }.filter { it.method == "POST" }.map { it.body!!.utf8() }
        assertEquals(
            listOf("""{"ids":[11],"action":"move","folderId":7}""", """{"ids":[14],"action":"move","folderId":7}"""),
            posts,
        )
    }

    @Test
    fun `junk moves the messages that are not in junk yet`() = runBlocking {
        fun thread(id: String, vararg messages: Pair<Int, String>) = """{"threadId":"$id","subject":"s","messages":[""" +
            messages.joinToString(",") { (mid, folder) ->
                """{"id":$mid,"threadId":"$id","accountId":1,"folderSpecialUse":"\\$folder","date":"2026-12-14T10:00:00.000Z"}"""
            } +
            "]}"
        route(
            "/api/v1/threads/t1" to json(thread("t1", 11 to "Inbox", 12 to "Junk")),
            "/api/v1/threads/t2" to json(thread("t2", 21 to "Inbox")),
            "/api/v1/messages/batch" to json("""{"moved":2}"""),
        )
        repo.junk(listOf("t1", "t2"))
        val requests = List(3) { server.takeRequest() }
        val post = requests.single { it.method == "POST" }
        assertEquals("""{"ids":[11,21],"action":"junk"}""", post.body!!.utf8())
        assertEquals(
            setOf("/api/v1/threads/t1", "/api/v1/threads/t2"),
            requests.filter {
                it.method == "GET"
            }.map { it.url.encodedPath }.toSet(),
        )
    }

    @Test
    fun `sync targets one mailbox or all of them`() = runBlocking {
        server.enqueue(json("""{"ok":true}"""))
        server.enqueue(json("""{"ok":true,"count":2}"""))
        repo.sync(3)
        repo.sync(null)
        assertEquals("/api/admin/accounts/3/sync", server.takeRequest().url.encodedPath)
        val all = server.takeRequest()
        assertEquals("/api/admin/accounts/sync", all.url.encodedPath)
        assertEquals("POST", all.method)
        assertEquals("1", all.headers["x-damail"])
    }

    @Test
    fun `semantic search posts the description and parses the answer`() = runBlocking {
        server.enqueue(
            json(
                """
                {"intent":"invoices","filters":"category:finance","keywords":[["invoice","receipt"]],
                 "relaxed":"keywords","candidates":9,
                 "items":[{"id":5,"threadId":"t5","accountId":1,"subject":"Invoice","fromName":"Shop",
                 "fromAddress":"shop@example.com","date":"2026-12-01T00:00:00.000Z","snippet":"","seen":false,
                 "flagged":false,"hasAttachments":true,"reason":"matches"}]}
                """.trimIndent(),
            ),
        )
        val result = repo.semanticSearch("last month's invoice")
        val request = server.takeRequest()
        assertEquals("/api/v1/search/semantic", request.url.encodedPath)
        assertEquals("""{"q":"last month's invoice","limit":20}""", request.body!!.utf8())
        assertEquals("invoices", result.intent)
        assertEquals("t5", result.items.single().threadId)
        assertEquals(listOf(listOf("invoice", "receipt")), result.keywords)
    }

    @Test
    fun `server errors surface with the localized text`() {
        server.enqueue(json("""{"error":"AI 未启用"}""", code = 500))
        val e = assertThrows(DamailException.Http::class.java) { runBlocking { repo.semanticSearch("x") } }
        assertEquals(500, e.status)
        assertEquals("AI 未启用", e.message)
    }

    @Test
    fun `navigation data loads, is cached, and one failing part does not hide the rest`() = runBlocking {
        route(
            "/api/v1/accounts" to
                json("""[{"id":1,"name":"Work","email":"work@example.com","status":"idle","inboxUnread":3,"messageCount":10}]"""),
            "/api/v1/folders" to json("""{"error":"nope"}""", 500),
            "/api/v1/labels" to
                json("""[{"id":4,"name":"Trips","names":{"en":"Trips","zh-CN":"旅行"},"color":"blue","pinned":true,"total":2,"unread":1}]"""),
            "/api/v1/categories" to json("""[{"key":"finance","name":"账单财务","description":"","i18n":{},"color":"gold","builtin":true}]"""),
            "/api/v1/stats" to
                json("""{"unreadTotal":5,"categories":{"finance":{"total":3,"unread":1}},"labels":{"4":{"total":2,"unread":1}}}"""),
        )
        assertFalse(repo.nav.value.ready)
        repo.refreshNav()
        val nav = repo.nav.value
        assertTrue(nav.ready)
        assertEquals("Work", nav.accounts.single().name)
        assertTrue(nav.folders.isEmpty())
        assertEquals("账单财务", nav.categoryName("finance"))
        assertEquals(5, nav.stats!!.unreadTotal)
        assertEquals(1, nav.stats!!.labels.getValue("4").unread)
        assertEquals(setOf("accounts", "labels", "categories", "stats"), dao.keys)

        // a cold start reads what was cached
        val cold = newRepo(dao)
        cold.loadCachedNav()
        assertEquals("Work", cold.nav.value.accounts.single().name)
        assertEquals("旅行", cold.nav.value.labels.single().names["zh-CN"])
    }

    @Test
    fun `an unchanged reload keeps the same navigation instance`() = runBlocking {
        route(
            "/api/v1/accounts" to json("[]"),
            "/api/v1/folders" to json("[]"),
            "/api/v1/labels" to json("[]"),
            "/api/v1/categories" to json("[]"),
            "/api/v1/stats" to json("{}"),
        )
        repo.refreshNav()
        val first = repo.nav.value
        repo.refreshNav()
        assertTrue(first === repo.nav.value)
    }

    @Test
    fun `recent searches keep the newest eight without duplicates`() = runBlocking {
        (1..10).forEach { repo.pushHistory("q$it") }
        repo.pushHistory("q5")
        val list = repo.searchHistory()
        assertEquals(8, list.size)
        assertEquals("q5", list.first())
        assertEquals(1, list.count { it == "q5" })
        assertEquals(listOf("q5"), repo.dropHistory("q10").take(1))
        assertTrue(repo.dropHistory(null).isEmpty())
        assertTrue(repo.searchHistory().isEmpty())
    }

    @Test
    fun `thread page round trips through the cache serializer`() = runBlocking {
        val page = DamailJson.decodeFromString(ThreadPage.serializer(), pageJson)
        repo.cachePage(ThreadQuery(view = "inbox"), page)
        assertEquals(page, repo.cachedPage(ThreadQuery(view = "inbox")))
    }
}
