package app.damail.android.feature.reader

import androidx.annotation.StringRes
import app.damail.android.core.model.Folder
import app.damail.android.core.model.Label
import app.damail.android.core.model.MailThread
import app.damail.android.core.model.MessageDetail
import app.damail.android.core.model.Risk
import java.io.File

/** One-off message for the snackbar. [seq] makes two equal messages distinct so the second is shown again. */
data class Notice(
    val seq: Long,
    @StringRes val res: Int? = null,
    val args: List<Any> = emptyList(),
    /** Text that is already localized (server messages). */
    val text: String? = null,
    val error: Throwable? = null,
)

/** A downloaded file waiting to be handed to another app by the screen (it needs an Activity context). */
data class FileAction(val seq: Long, val file: File, val declaredType: String, val share: Boolean)

/** Everything the thread screen shows. One instance per real change; per-message state is keyed by message id. */
data class ThreadUiState(
    val loading: Boolean = true,
    val thread: MailThread? = null,
    /** The thread could not be loaded and nothing is cached. */
    val error: Throwable? = null,
    val notFound: Boolean = false,
    val expanded: Set<Long> = emptySet(),
    /** Messages whose remote images the user asked for. */
    val imagesAllowed: Set<Long> = emptySet(),
    /** Messages showing the original although a translation exists. */
    val showOriginal: Set<Long> = emptySet(),
    val translating: Set<Long> = emptySet(),
    /** The AI queue was full; translating is paused until the server's Retry-After has passed. */
    val translateCooldown: Boolean = false,
    val reanalyzing: Set<Long> = emptySet(),
    /** `<message>:<attachment>` keys being downloaded. */
    val downloading: Set<String> = emptySet(),
    /** A thread-level change is in flight. */
    val working: Boolean = false,
    /** Settings: always load remote images (never for mail judged dangerous). */
    val autoLoadImages: Boolean = false,
    /** Settings: summaries at the top of a conversation; the user hides them there. */
    val showSummaries: Boolean = true,
    /** Folders by mailbox and all labels, fetched when a picker opens. */
    val folders: Map<Long, List<Folder>> = emptyMap(),
    val labels: List<Label>? = null,
    val notice: Notice? = null,
    val fileAction: FileAction? = null,
    /** The conversation was archived, deleted, ...: the screen goes on to the next one, or back to the list. */
    val leave: Boolean = false,
)

/** Remote images load on request or by setting; mail judged dangerous always asks first. */
fun ThreadUiState.loadsRemoteImages(message: MessageDetail): Boolean =
    message.id in imagesAllowed || (autoLoadImages && message.security?.verdict != Risk.Dangerous)
