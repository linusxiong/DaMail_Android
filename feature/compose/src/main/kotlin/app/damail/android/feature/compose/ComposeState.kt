package app.damail.android.feature.compose

import app.damail.android.core.model.AccountSummary
import app.damail.android.core.model.Address
import app.damail.android.core.model.BodyFormat
import app.damail.android.core.model.ComposeMode
import app.damail.android.core.model.DraftAttachment
import app.damail.android.core.model.DraftStatus
import app.damail.android.core.model.editable

/** What the route asks for: open [draftId], or create a draft first (new mail, reply, forward, `mailto:`). */
internal data class ComposeArgs(
    val draftId: Long? = null,
    val mode: ComposeMode = ComposeMode.New,
    val sourceMessageId: Long? = null,
    val to: String? = null,
    val cc: String? = null,
    val bcc: String? = null,
    val subject: String? = null,
    val body: String? = null,
)

internal enum class RecipientField { To, Cc, Bcc }

/** One file being uploaded, or that failed to upload. */
internal data class UploadItem(val id: Long, val name: String, val size: Long, val sent: Long = 0, val error: Throwable? = null) {
    val fraction: Float get() = if (size > 0) (sent.toFloat() / size).coerceIn(0f, 1f) else 0f
}

internal sealed interface SendPhase {
    data object Idle : SendPhase

    /** The send request is on its way. */
    data object Sending : SendPhase

    /** Accepted by the server. [scheduled]: the user picked a time; otherwise this is the undo window. */
    data class Queued(val scheduled: Boolean, val sendAt: String?, val undoSeconds: Int) : SendPhase
}

/** One-off feedback shown above the form until the next edit. */
internal sealed interface ComposeMessage {
    data class Error(val cause: Throwable) : ComposeMessage

    data object NeedRecipients : ComposeMessage

    data object EmptyMail : ComposeMessage

    /** The server's copy changed while the user was reviewing; the latest version is shown again. */
    data object DraftChanged : ComposeMessage
}

/** What a mail is held up for until the user says yes. Any other goes at once: it can be taken back for a few seconds. */
internal enum class SendQuestion { NoSubject, NoAttachment, NoSubjectNorAttachment, Approve }

internal sealed interface ComposeUiState {
    data object Loading : ComposeUiState

    data class Failed(val error: Throwable) : ComposeUiState

    /** Sent, deleted or rejected: the screen pops. */
    data object Done : ComposeUiState

    /**
     * The open draft. Subject and body text are deliberately not here: the text fields own their text while
     * typing (a state round trip through a flow drops keystrokes) and report changes to the view model.
     * [initialSubject], [initialBodyHtml] seed them; [generation] changes when the server copy is loaded
     * again, which rebuilds the editors.
     */
    data class Ready(
        val draftId: Long,
        val generation: Int,
        val status: DraftStatus,
        val mode: ComposeMode,
        val source: String,
        val note: String?,
        /** Why the last attempt failed or the mail was rejected; also a warning on a sent mail. */
        val failure: String?,
        val accounts: List<AccountSummary>,
        val accountId: Long,
        val fromAddress: String?,
        val to: List<Address>,
        val cc: List<Address>,
        val bcc: List<Address>,
        val initialSubject: String,
        val initialBodyHtml: String,
        val bodyFormat: BodyFormat,
        /** Source editor instead of the rich one: chosen by the user, or forced by content the rich editor cannot show. */
        val sourceView: Boolean,
        val includeSignature: Boolean,
        /** Mailbox id to signature HTML, only mailboxes that have one. */
        val signatures: Map<Long, String>,
        val includeQuote: Boolean,
        val quoteText: String?,
        val attachments: List<DraftAttachment>,
        val uploads: List<UploadItem>,
        val followUpDays: Int?,
        val threadId: String?,
        val revision: Int,
        val sendAt: String?,
        val sentAt: String?,
        val sendDelaySec: Int,
        val save: SaveState,
        val send: SendPhase,
        val message: ComposeMessage?,
    ) : ComposeUiState {
        val editable: Boolean get() = status.editable && send is SendPhase.Idle
        val uploading: Boolean get() = uploads.any { it.error == null }

        /** A blank mail, as the "new mail" button makes it: not a reply or forward, and to nobody yet. */
        val startsEmpty: Boolean get() = mode == ComposeMode.New && to.isEmpty()
        val signature: String? get() = signatures[accountId]

        fun recipients(field: RecipientField): List<Address> = when (field) {
            RecipientField.To -> to
            RecipientField.Cc -> cc
            RecipientField.Bcc -> bcc
        }
    }
}
