package app.damail.android.feature.mail.list

import app.damail.android.core.model.ThreadSummary
import app.damail.android.feature.mail.data.MailNav
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the user is asked before mail goes where it is not taken back in passing (docs/spec/ui.md). */
enum class Question { Delete, DeleteForever, Junk }

/** Something to be done with the rows [ids] of a list. */
sealed interface RowChange {
    val ids: Set<String>

    data class Act(val action: RowAction, override val ids: Set<String>) : RowChange

    /** To a folder of their mailbox. */
    data class Move(val folderId: Long, override val ids: Set<String>) : RowChange
}

/** The question in front of this action; null: it runs at once. No `else`: a new action has to decide. */
internal val RowAction.question: Question?
    get() = when (this) {
        RowAction.Trash -> Question.Delete

        RowAction.Delete -> Question.DeleteForever

        RowAction.Junk -> Question.Junk

        RowAction.Read, RowAction.Unread, RowAction.Star, RowAction.Unstar, RowAction.Archive, RowAction.Inbox,
        RowAction.DismissNeedsReply, RowAction.RestoreNeedsReply,
        -> null
    }

/** The question in front of [change]: a folder counts as what it is for, so moving to Trash is deleting. */
internal fun questionFor(change: RowChange, nav: MailNav): Question? = when (change) {
    is RowChange.Act -> change.action.question

    is RowChange.Move ->
        when (nav.folderById[change.folderId]?.specialUse) {
            MailNav.TRASH -> Question.Delete
            MailNav.JUNK -> Question.Junk
            else -> null
        }
}

/** A change waiting for the answer to [question]. [rows]: what it is about, as the list showed it when it was asked. */
data class PendingChange(val question: Question, val change: RowChange, val rows: List<ThreadSummary>)

/**
 * The one way from the swipes, bars, menus and sheets of a page to its list ([controller]). What [questionFor] names
 * waits in [pending] until the page has asked; the list and its selection stay as they are meanwhile. Kept by the view
 * model, so the question is still there after a rotation.
 */
class RowChanges(private val controller: ThreadListController, private val nav: () -> MailNav) {
    private val _pending = MutableStateFlow<PendingChange?>(null)
    val pending: StateFlow<PendingChange?> = _pending.asStateFlow()

    /** [ids]: default, the selection. */
    fun act(action: RowAction, ids: Set<String>? = null) = request(RowChange.Act(action, ids ?: controller.state.value.selected))

    /** Moves threads ([ids], default: the selection) to a folder of their mailbox. */
    fun move(folderId: Long, ids: Set<String>? = null) = request(RowChange.Move(folderId, ids ?: controller.state.value.selected))

    private fun request(change: RowChange) {
        val question = questionFor(change, nav()) ?: return run(change)
        val rows = controller.state.value.items.filter { it.threadId in change.ids }
        // A second question (two rows swiped at once) must not take the place of the one being read.
        if (rows.isNotEmpty()) _pending.compareAndSet(null, PendingChange(question, change, rows))
    }

    fun confirm() {
        val asked = _pending.value ?: return
        _pending.value = null
        run(asked.change, asked.rows)
    }

    fun dismiss() {
        _pending.value = null
    }

    private fun run(change: RowChange, asked: List<ThreadSummary> = emptyList()) = when (change) {
        is RowChange.Act -> controller.act(change.action, change.ids, asked)

        is RowChange.Move ->
            controller.move(change.ids, change.folderId, listContext(controller.state.value.filter, nav()).movesOutOf, asked)
    }
}
