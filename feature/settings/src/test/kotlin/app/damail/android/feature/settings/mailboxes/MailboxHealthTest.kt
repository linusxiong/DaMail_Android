package app.damail.android.feature.settings.mailboxes

import app.damail.android.core.model.AccountStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class MailboxHealthTest {
    @Test
    fun `idle without an error is healthy`() {
        assertEquals(MailboxHealth.Healthy, mailboxHealth(AccountStatus.Idle, null))
        assertEquals(MailboxHealth.Healthy, mailboxHealth(AccountStatus.Idle, "  "))
    }

    @Test
    fun `an error status is a problem, with or without text`() {
        assertEquals(MailboxHealth.Problem, mailboxHealth(AccountStatus.Error, null))
        assertEquals(MailboxHealth.Problem, mailboxHealth(AccountStatus.Error, "Login failed"))
    }

    @Test
    fun `an error text overrides an idle or unknown status`() {
        assertEquals(MailboxHealth.Problem, mailboxHealth(AccountStatus.Idle, "Login failed"))
        assertEquals(MailboxHealth.Problem, mailboxHealth(AccountStatus.Unknown, "Login failed"))
    }

    @Test
    fun `syncing and connecting are working, a reconnect with a reason is a warning`() {
        assertEquals(MailboxHealth.Working, mailboxHealth(AccountStatus.Syncing, null))
        assertEquals(MailboxHealth.Working, mailboxHealth(AccountStatus.Connecting, null))
        assertEquals(MailboxHealth.Reconnecting, mailboxHealth(AccountStatus.Connecting, "Connection lost; reconnecting"))
    }

    @Test
    fun `disabled and unknown are neutral`() {
        assertEquals(MailboxHealth.Disabled, mailboxHealth(AccountStatus.Disabled, null))
        assertEquals(MailboxHealth.Unknown, mailboxHealth(AccountStatus.Unknown, null))
    }
}
