package app.damail.android.feature.people

/** Synthetic server responses (example.com / local.test only). */
object Fixtures {
    fun contact(address: String, name: String? = null, alias: String? = null, ignored: Boolean = false, received: Int = 3, sent: Int = 1) =
        """{"address":"$address","name":${name?.let {
            "\"$it\""
        } ?: "null"},"alias":${alias?.let {
            "\"$it\""
        } ?: "null"},"received":$received,"sent":$sent,"lastDate":"2026-12-10T09:00:00.000Z","ignored":$ignored}"""

    fun contacts(total: Int, vararg rows: String) = """{"total":$total,"items":[${rows.joinToString(",")}]}"""

    fun subscription(
        id: Long,
        method: String = "one-click",
        url: String? = null,
        unsubscribed: String? = null,
        count: Int = 6,
        unread: Int = 5,
    ) = """{"accountId":1,"listKey":"list-$id","name":"News $id","address":"news$id@example.com","count":$count,"unread":$unread,
        "lastDate":"2026-12-12T09:00:00.000Z","latestMessageId":$id,"threadId":"t$id","oneClick":${method == "one-click"},"method":"$method","fromBody":false,
        ${url?.let { "\"url\":\"$it\"," } ?: ""}
        "unsubscribed":${unsubscribed ?: "null"}}"""

    fun subscriptions(total: Int, all: Int = total, rarely: Int = 1, done: Int = 0, vararg rows: String) =
        """{"items":[${rows.joinToString(",")}],"total":$total,"counts":{"all":$all,"ignored":$rarely,"unsubscribed":$done}}"""
}
