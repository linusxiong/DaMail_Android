package app.damail.android.feature.mail.mailboxes

import app.damail.android.core.model.AccountStatus
import app.damail.android.core.model.AccountSummary
import app.damail.android.core.model.Folder
import app.damail.android.core.model.Label
import app.damail.android.core.model.MailBatchResult
import app.damail.android.core.model.MailCategory
import app.damail.android.core.model.MailStats
import app.damail.android.core.model.MailThread
import app.damail.android.core.model.MarkReadRequest
import app.damail.android.core.model.MarkReadResult
import app.damail.android.core.model.MessageBatchRequest
import app.damail.android.core.model.SemanticSearchRequest
import app.damail.android.core.model.SemanticSearchResult
import app.damail.android.core.model.SyncResponse
import app.damail.android.core.model.ThreadBatchRequest
import app.damail.android.core.model.ThreadPage
import app.damail.android.core.network.api.MailActionsApi
import app.damail.android.core.network.api.MailApi
import java.util.concurrent.atomic.AtomicInteger

/** Two mailboxes with folders, a label and a category. Synthetic data only. */
internal class NavMailApi : MailApi {
    @Volatile var lastSyncAt = "2026-12-14T10:00:00.000Z"

    @Volatile var accountCount = 2
    val accountsCalls = AtomicInteger()

    override suspend fun accounts(): List<AccountSummary> {
        accountsCalls.incrementAndGet()
        return listOf(
            AccountSummary(1, "Work", "work@example.com", inboxUnread = 4, lastSyncAt = lastSyncAt),
            AccountSummary(2, "Home", "home@example.com", status = AccountStatus.Error),
        ).take(accountCount)
    }

    override suspend fun folders() = listOf(
        Folder(10, 1, "INBOX", "INBOX", specialUse = "\\Inbox"),
        Folder(11, 1, "Projects", "Projects", unreadCount = 2, localCount = 5),
        Folder(12, 1, "Projects/Atlas", "Atlas", localCount = 3),
        Folder(20, 2, "INBOX", "INBOX", specialUse = "\\Inbox"),
    )

    override suspend fun labels() = listOf(Label(1, "Invoices", color = "blue", pinned = true, total = 3, unread = 1))

    override suspend fun stats() = MailStats(inboxUnreadTotal = 4, starredTotal = 2, draftsTotal = 1)

    override suspend fun threads(view: String?, accountId: Long?, folderId: Long?, query: String?, cursor: String?, limit: Int?) =
        ThreadPage(emptyList(), null)

    override suspend fun thread(threadId: String) = MailThread(threadId)

    override suspend fun categories() = listOf(MailCategory("receipts", "Receipts", color = "blue"))
}

internal class SyncActionsApi : MailActionsApi {
    val syncs = AtomicInteger()

    @Volatile var failSync = false
    var onSync: () -> Unit = {}

    override suspend fun threadsBatch(body: ThreadBatchRequest) = MailBatchResult()

    override suspend fun messagesBatch(body: MessageBatchRequest) = MailBatchResult()

    override suspend fun markRead(body: MarkReadRequest) = MarkReadResult()

    override suspend fun semanticSearch(body: SemanticSearchRequest) = SemanticSearchResult()

    override suspend fun syncAll(): SyncResponse {
        if (failSync) throw java.io.IOException("offline")
        syncs.incrementAndGet()
        onSync()
        return SyncResponse()
    }

    override suspend fun syncAccount(accountId: Long) = error("the mailboxes page syncs all mailboxes")
}
