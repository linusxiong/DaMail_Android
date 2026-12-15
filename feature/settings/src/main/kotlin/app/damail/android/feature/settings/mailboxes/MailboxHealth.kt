package app.damail.android.feature.settings.mailboxes

import app.damail.android.core.model.AccountStatus

/** What a mailbox's status dot and label say. Same reading as the web: only `error` is red (ADR 0013). */
internal enum class MailboxHealth {
    /** Idle and no error: green. */
    Healthy,

    /** Syncing or connecting: primary. */
    Working,

    /** Reconnecting after the connection dropped: amber, with the reason. */
    Reconnecting,

    /** Sync failed: red, with the reason. */
    Problem,

    /** Switched off: grey. */
    Disabled,

    /** The server sent a status this app does not know and no error: grey. */
    Unknown,
}

/**
 * A non-blank [lastError] on a mailbox that claims to be fine is still a problem, so the dot never says
 * green over an error text. The server clears the text whenever it reports `syncing` or `idle`, so in
 * practice this only matters for stale or partial data.
 */
internal fun mailboxHealth(status: AccountStatus, lastError: String?): MailboxHealth {
    val hasError = !lastError.isNullOrBlank()
    return when (status) {
        AccountStatus.Error -> MailboxHealth.Problem
        AccountStatus.Disabled -> MailboxHealth.Disabled
        AccountStatus.Syncing -> MailboxHealth.Working
        AccountStatus.Connecting -> if (hasError) MailboxHealth.Reconnecting else MailboxHealth.Working
        AccountStatus.Idle -> if (hasError) MailboxHealth.Problem else MailboxHealth.Healthy
        AccountStatus.Unknown -> if (hasError) MailboxHealth.Problem else MailboxHealth.Unknown
    }
}
