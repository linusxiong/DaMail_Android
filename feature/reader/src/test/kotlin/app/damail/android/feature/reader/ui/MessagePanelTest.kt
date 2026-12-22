package app.damail.android.feature.reader.ui

import app.damail.android.core.model.Address
import app.damail.android.core.model.FollowUpBrief
import app.damail.android.core.model.FollowUpStatus
import app.damail.android.core.model.Insight
import app.damail.android.core.model.Translation
import app.damail.android.core.model.UnsubscribeInfo
import app.damail.android.core.model.UnsubscribeState
import app.damail.android.feature.reader.message
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The panel is the only way to most of what the reader can do: nothing may drop out of it. */
class MessagePanelTest {
    private val conversation = PanelContext(conversation = true)

    private fun rows(message: app.damail.android.core.model.MessageDetail, context: PanelContext = PanelContext()) =
        panelGroups(message, context).flatten()

    @Test fun `reply all needs a second recipient`() {
        val one = message(1)
        assertEquals(listOf(PanelAction.Reply, PanelAction.Forward, PanelAction.Delete), panelTiles(one))
        val two = one.copy(cc = listOf(Address(address = "b@example.com")))
        assertEquals(listOf(PanelAction.Reply, PanelAction.ReplyAll, PanelAction.Forward, PanelAction.Delete), panelTiles(two))
    }

    @Test fun `a plain received message offers what applies to it, in groups`() {
        assertEquals(
            listOf(
                listOf(PanelAction.Flag, PanelAction.MarkUnread),
                listOf(PanelAction.Move, PanelAction.Archive, PanelAction.Junk),
                listOf(PanelAction.Translate, PanelAction.Labels),
                listOf(PanelAction.AskAi, PanelAction.SearchSender, PanelAction.Source, PanelAction.Refresh),
            ),
            panelGroups(message(1), PanelContext()),
        )
    }

    @Test fun `every action is reachable for some message`() {
        val translation = Translation(language = "English", subject = "", body = "x")
        val seen =
            listOf(
                message(1, insight = Insight(summary = "s", needsReply = true)).copy(
                    cc = listOf(Address(address = "b@example.com")),
                    unsubscribe = UnsubscribeInfo("one-click"),
                ) to conversation,
                message(2, seen = false, flagged = true, folder = "Junk", special = "\\Junk", insight = Insight(replyDismissed = true))
                    .copy(translation = translation) to conversation.copy(threadInJunk = true, showingTranslation = true),
                message(3, folder = "Sent", special = "\\Sent").copy(translation = translation) to PanelContext(),
            ).flatMapTo(HashSet()) { (message, context) -> panelTiles(message) + rows(message, context) }
        assertEquals(PanelAction.entries.toSet(), seen)
    }

    @Test fun `only own mail has a reminder, only received mail an unsubscribe`() {
        val own = message(1, folder = "Sent", special = "\\Sent").copy(unsubscribe = UnsubscribeInfo("one-click"))
        assertTrue(PanelAction.Remind in rows(own))
        assertFalse(PanelAction.Unsubscribe in rows(own))
        assertFalse(PanelAction.Remind in rows(message(1)))
        // Without a Message-ID the server could not recognise the answer.
        assertFalse(PanelAction.Remind in rows(own.copy(messageId = null)))
    }

    @Test fun `what is under way or done cannot be started again`() {
        val message = message(1, insight = Insight(summary = "s"))
        assertFalse(panelEnabled(PanelAction.Translate, message, PanelContext(translating = true)))
        assertFalse(panelEnabled(PanelAction.TranslateAgain, message, PanelContext(translateCooldown = true)))
        // Switching between original and translation needs no AI: never blocked.
        assertTrue(panelEnabled(PanelAction.ShowOriginal, message, PanelContext(translating = true, translateCooldown = true)))
        assertFalse(panelEnabled(PanelAction.Reanalyze, message, PanelContext(reanalyzing = true)))
        assertFalse(panelEnabled(PanelAction.Archive, message, PanelContext(working = true)))

        fun unsubscribed(status: String?) =
            message.copy(unsubscribe = UnsubscribeInfo("one-click", unsubscribed = status?.let { UnsubscribeState(it, "") }))
        assertTrue(panelEnabled(PanelAction.Unsubscribe, unsubscribed(null), PanelContext()))
        assertTrue(panelEnabled(PanelAction.Unsubscribe, unsubscribed("failed"), PanelContext()))
        assertFalse(panelEnabled(PanelAction.Unsubscribe, unsubscribed("done"), PanelContext()))

        val replied = message.copy(followUp = FollowUpBrief(1, FollowUpStatus.Replied))
        assertFalse(panelEnabled(PanelAction.Remind, replied, PanelContext()))
        assertTrue(panelEnabled(PanelAction.Remind, message.copy(followUp = FollowUpBrief(1, FollowUpStatus.Done)), PanelContext()))
    }
}
