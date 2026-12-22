package app.damail.android.feature.mail

import app.damail.android.core.model.InsightBrief
import app.damail.android.core.model.Label
import app.damail.android.core.model.LabelBrief
import app.damail.android.core.model.ThreadPage
import app.damail.android.core.model.ThreadSummary

/** One mail of a [FakeInbox]; a higher [id] is newer. */
data class FakeMail(
    val id: Long,
    val thread: String = "t$id",
    val category: String? = null,
    val labels: Set<Long> = emptySet(),
    val inInbox: Boolean = true,
    val unread: Boolean = false,
)

/**
 * GET /api/v1/threads?view=inbox as the server answers it (docs/spec/api.md, checked on the test instance): the search is
 * about single mails, a conversation comes with the date and category of its newest mail that matches, but with the labels
 * and the unread state of all its mail, also outside the inbox.
 */
class FakeInbox(var mails: List<FakeMail>, val labels: List<Label> = emptyList()) {
    /** What was asked, with the cursor. */
    val asked = mutableListOf<Pair<String?, String?>>()

    fun threads(search: String?, cursor: String?, limit: Int): ThreadPage {
        asked += search to cursor
        val rows = rows(search).filter { cursor == null || it.latestMessageId < cursor.toLong() }
        val page = rows.take(limit)
        return ThreadPage(page, page.lastOrNull()?.latestMessageId?.toString().takeIf { rows.size > limit })
    }

    fun rows(search: String?): List<ThreadSummary> {
        val words = Regex("(\\w+):(?:\"([^\"]*)\"|(\\S+))").findAll(search.orEmpty()).map {
            it.groupValues[1] to
                (it.groupValues[2] + it.groupValues[3])
        }.toList()
        val categories = words.filter { it.first == "category" }.map { it.second }
        val names = words.filter { it.first == "label" }.map { it.second.lowercase() }
        val unread = "is" to "unread" in words
        return mails
            .filter { mail ->
                mail.inInbox && (categories.isEmpty() || mail.category in categories) && (!unread || mail.unread) &&
                    names.all { name ->
                        labels.any { l ->
                            l.id in mail.labels &&
                                (listOf(l.name) + l.names.values).any { it.lowercase() == name }
                        }
                    }
            }.groupBy { it.thread }
            .values.map { matches -> row(matches.maxBy { it.id }) }
            .sortedByDescending { it.latestMessageId }
    }

    private fun row(newest: FakeMail): ThreadSummary {
        val all = mails.filter { it.thread == newest.thread }
        return thread(newest.thread, lastDate = date(newest.id), latestId = newest.id, unread = all.any { it.unread }).copy(
            messageCount = all.size,
            insight = newest.category?.let { InsightBrief(category = it) },
            labels = all.flatMap { it.labels }.distinct().sorted().map { id -> LabelBrief(id, labels.first { it.id == id }.name) },
        )
    }

    private fun date(id: Long) = "2026-12-%02dT%02d:%02d:00.000Z".format(1 + id / 1440, id / 60 % 24, id % 60)
}
