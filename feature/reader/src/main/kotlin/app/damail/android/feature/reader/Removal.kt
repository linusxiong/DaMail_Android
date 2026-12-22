package app.damail.android.feature.reader

import app.damail.android.core.model.Folder
import app.damail.android.core.model.MessageAction
import app.damail.android.core.model.MessageDetail
import kotlinx.serialization.Serializable

/**
 * Mail about to be taken away, which is only done once the user said yes. The question counts exactly these [ids], so
 * exactly these go: a message that arrives while it is open stays.
 */
@Serializable
data class Removal(
    val kind: Kind,
    val ids: List<Long>,
    /** All that applies in a conversation of several messages, as opposed to one message. */
    val conversation: Boolean = false,
    /** The folder it was moved to by name; null: wherever the server keeps such mail. */
    val folderId: Long? = null,
) {
    @Serializable
    enum class Kind { Trash, Junk, Purge }
}

internal val Removal.Kind.action: MessageAction
    get() = when (this) {
        Removal.Kind.Trash -> MessageAction.Trash
        Removal.Kind.Junk -> MessageAction.Junk
        Removal.Kind.Purge -> MessageAction.Delete
    }

/** Whether there is anything to do for [message]: what is in Trash is not moved there again, and only that is deleted for good. */
internal fun Removal.Kind.concerns(message: MessageDetail): Boolean = when (this) {
    Removal.Kind.Trash -> !message.inTrash
    Removal.Kind.Junk -> !message.inJunk
    Removal.Kind.Purge -> message.inTrash
}

/** Picking Trash or Junk as the folder to move to is deleting or marking as junk by another way, and asks the same question. */
internal val Folder.removal: Removal.Kind?
    get() = when (specialUse) {
        TRASH -> Removal.Kind.Trash
        JUNK -> Removal.Kind.Junk
        else -> null
    }
