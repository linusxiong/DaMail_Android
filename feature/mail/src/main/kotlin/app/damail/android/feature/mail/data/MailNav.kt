package app.damail.android.feature.mail.data

import app.damail.android.core.model.AccountSummary
import app.damail.android.core.model.Folder
import app.damail.android.core.model.Label
import app.damail.android.core.model.MailCategory
import app.damail.android.core.model.MailStats

/**
 * Everything the view picker and the list rows need to know about the mailboxes: accounts, folders,
 * labels, categories and the counters. Compared by identity on purpose (it holds lists): the
 * repository only creates a new instance when a part really changed.
 */
class MailNav(
    val accounts: List<AccountSummary> = emptyList(),
    val folders: List<Folder> = emptyList(),
    val labels: List<Label> = emptyList(),
    val categories: List<MailCategory> = emptyList(),
    val stats: MailStats? = null,
    /** False until something (cache or network) has been loaded. */
    val ready: Boolean = false,
) {
    val accountById: Map<Long, AccountSummary> by lazy { accounts.associateBy { it.id } }
    val folderById: Map<Long, Folder> by lazy { folders.associateBy { it.id } }
    private val categoryByKey: Map<String, MailCategory> by lazy { categories.associateBy { it.key } }

    /** More than one mailbox: rows name the mailbox they came from. */
    val multiAccount: Boolean get() = accounts.size > 1

    /** The "All" view only differs from inbox + sent + junk when some mailbox syncs other folders. */
    val hasExtraFolders: Boolean by lazy {
        folders.any { it.syncEnabled && !it.isInbox() && it.specialUse !in SYSTEM_FOLDERS }
    }
    val hasJunk: Boolean by lazy { folders.any { it.syncEnabled && it.specialUse == JUNK } }

    fun syncedFolders(accountId: Long): List<Folder> = folders.filter {
        it.accountId == accountId && it.syncEnabled
    }.sortedWith(FolderOrder)

    fun categoryName(key: String): String = categoryByKey[key]?.name?.takeIf { it.isNotBlank() } ?: key

    fun categoryColor(key: String): String? = categoryByKey[key]?.color

    companion object {
        const val JUNK = "\\Junk"
        const val TRASH = "\\Trash"
        private val SYSTEM_FOLDERS = setOf("\\Inbox", "\\Sent", "\\Drafts", TRASH, JUNK)
    }
}

fun Folder.isInbox() = specialUse == "\\Inbox" || path.equals("INBOX", ignoreCase = true)

private val FOLDER_RANK = listOf("\\Inbox", "\\Sent", "\\Drafts", "\\Archive", "\\All", "\\Flagged", "\\Junk", "\\Trash")

private fun Folder.rank(): Int = if (path.equals("INBOX", ignoreCase = true)) {
    0
} else {
    FOLDER_RANK.indexOf(specialUse).let {
        if (it <
            0
        ) {
            FOLDER_RANK.size
        } else {
            it
        }
    }
}

/** System folders first in the usual order, custom ones after, by name. */
internal val FolderOrder: Comparator<Folder> = compareBy<Folder> { it.rank() }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
