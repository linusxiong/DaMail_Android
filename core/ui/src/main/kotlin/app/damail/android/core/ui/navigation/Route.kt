package app.damail.android.core.ui.navigation

import app.damail.android.core.model.ComposeMode
import app.damail.android.core.model.MailView
import kotlinx.serialization.Serializable
import top.yukonga.miuix.kmp.nav.core.NavKey

/**
 * Every destination of the app. One sealed hierarchy because miuix-nav saves the back stack with a
 * closed polymorphic serializer. Owning feature module noted per group; screens for a route are
 * registered by that module's `NavEntryBuilder.xxxEntries()` (docs/spec/architecture.md).
 * Route values must stay small and serializable: ids and filters, never loaded data.
 */
@Serializable
sealed interface Route : NavKey {
    /** Tabbed home: mail, overview, assistant, settings (app). */
    @Serializable
    data object Main : Route

    // feature:mail
    @Serializable
    data class Mailbox(val filter: MailFilter) : Route

    @Serializable
    data class Search(val filter: MailFilter = MailFilter(view = MailView.All)) : Route

    // feature:reader
    @Serializable
    data class Thread(val threadId: String, val focusMessageId: Long? = null) : Route

    // feature:compose
    @Serializable
    data class Compose(
        val draftId: Long? = null,
        val mode: ComposeMode = ComposeMode.New,
        val sourceMessageId: Long? = null,
        val to: String? = null,
        /** From a `mailto:` link (RFC 6068): see [MailtoLink]. Plain-text body. */
        val cc: String? = null,
        val bcc: String? = null,
        val subject: String? = null,
        val body: String? = null,
    ) : Route

    // feature:outbox
    @Serializable
    data object Outbox : Route

    // feature:home
    @Serializable
    data object Analytics : Route

    @Serializable
    data object Reports : Route

    @Serializable
    data class Report(val id: Long) : Route

    // feature:people
    @Serializable
    data object Contacts : Route

    @Serializable
    data object Subscriptions : Route

    // feature:assistant
    @Serializable
    data class AssistantChat(val conversationId: Long? = null, val contextThreadId: String? = null) : Route

    // feature:settings
    @Serializable
    data object Mailboxes : Route

    @Serializable
    data object Appearance : Route

    @Serializable
    data object NotificationSettings : Route

    @Serializable
    data object About : Route

    @Serializable
    data object WebPages : Route

    @Serializable
    data object Licenses : Route

    // feature:reader (continued): original RFC 822 source of one message
    @Serializable
    data class MessageSource(val messageId: Long) : Route

    // feature:settings (continued): crash and ANR reports kept on the device
    @Serializable
    data object Diagnostics : Route

    @Serializable
    data class DiagnosticReport(val id: String) : Route

    // feature:settings (continued): the app language (Android 13+)
    @Serializable
    data object LanguageSettings : Route

    // feature:mail (continued): the tabs over the inbox, and one of them; null = a new one
    @Serializable
    data object InboxTabs : Route

    @Serializable
    data class InboxTabEdit(val id: String? = null) : Route
}

/** What a thread list shows. Maps 1:1 to GET /api/v1/threads query parameters. */
@Serializable
data class MailFilter(
    val view: MailView? = MailView.Inbox,
    val accountId: Long? = null,
    val folderId: Long? = null,
    /** Server search syntax, e.g. `category:finance`, `is:needs-reply`, `label:<name>`. */
    val query: String? = null,
    /** Display title when the filter itself has no good name (folder / label lists). */
    val title: String? = null,
)

enum class MainTab { Mail, Home, Assistant, Settings }
