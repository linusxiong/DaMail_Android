package app.damail.android.feature.home

/** Synthetic server responses (example.com / local.test only). */
object Fixtures {
    const val STATS =
        """{"accounts":[{"id":1,"email":"alice@local.test","status":"idle","inboxUnread":3,"messageCount":10},
            {"id":2,"email":"bob@local.test","status":"error","inboxUnread":0,"messageCount":4}],
           "inboxUnreadTotal":3,"receivedToday":2,"importantUnread":1,"followUpsDue":0,"unreadTotal":3,"riskyUnread":0,"draftsTotal":1}"""

    fun thread(id: String, subject: String = "Subject $id") =
        """{"threadId":"$id","latestMessageId":${id.hashCode().toLong() and 0xffff},"subject":"$subject","from":{"name":"Sender $id","address":"$id@example.com"},"lastDate":"2026-12-14T08:00:00Z","unread":true}"""

    fun threads(vararg ids: String, next: String? = null) =
        """{"items":[${ids.joinToString(",") { thread(it) }}],"nextCursor":${next?.let { "\"$it\"" } ?: "null"}}"""

    fun reportSummary(
        id: Long,
        kind: String = "daily",
        periodStart: String = "2026-12-13T00:00:00.000Z",
        periodEnd: String = "2026-12-14T00:00:00.000Z",
    ) =
        """{"id":$id,"kind":"$kind","title":"Report $id","periodStart":"$periodStart","periodEnd":"$periodEnd","createdAt":"2026-12-14T08:00:00.000Z","received":7}"""

    fun report(
        id: Long,
        kind: String = "daily",
        periodStart: String = "2026-12-13T00:00:00.000Z",
        periodEnd: String = "2026-12-14T00:00:00.000Z",
        summary: String? = "- Quiet day",
    ) =
        """{"id":$id,"kind":"$kind","title":"Report $id","periodStart":"$periodStart","periodEnd":"$periodEnd","createdAt":"2026-12-14T08:00:00.000Z",
        "summary":${summary?.let { "\"$it\"" } ?: "null"},"summaryError":null,
        "data":{"until":"$periodEnd","received":7,"receivedPrev":5,"sent":2,"unreadNow":3,"analyzed":6,"verificationCount":1,
          "byAccount":[{"accountId":1,"name":"Alice","email":"alice@local.test","received":7,"sent":2}],
          "byCategory":[{"category":"work","label":"Work","count":4}],
          "byDay":[{"date":"2026-12-13","received":7,"sent":2}],
          "topSenders":[{"name":"Sender","address":"s@example.com","count":3}],
          "important":[],"needsReply":[],
          "bills":[{"id":9,"threadId":"t9","subject":"Invoice","from":"Billing","summary":null,"date":"2026-12-13T10:00:00.000Z","accountId":1,"amount":"$12.50","dueDate":"2026-12-20"}],
          "drafts":{"sent":1,"failed":0,"pending":2}}}"""

    fun analytics(days: Int, received: Int = 10) =
        """{"days":$days,"start":"2026-12-01T00:00:00.000Z","until":"2026-12-14T08:00:00.000Z","bucket":"day",
        "totals":{"received":$received,"receivedPrev":5,"sent":3,"sentPrev":3,"senders":4,"analyzed":9,"needsReply":2,"replied":1},
        "series":[{"date":"2026-12-13","received":6,"sent":1},{"date":"2026-12-14","received":4,"sent":2}],
        "heatmap":[[0,0,1],[2]],
        "categories":[{"category":"work","label":"Work","count":6,"unread":1},{"category":"unanalyzed","label":"","count":4,"unread":0}],
        "senders":[{"address":"s@example.com","name":"Sender","count":5,"unread":1,"last":"2026-12-14T08:00:00.000Z"}],
        "domains":[{"domain":"example.com","count":9}],
        "accounts":[{"accountId":1,"name":"Alice","email":"alice@local.test","received":10,"sent":3}],
        "backlog":{"d1":1,"d7":2,"d30":3,"older":4}}"""
}
