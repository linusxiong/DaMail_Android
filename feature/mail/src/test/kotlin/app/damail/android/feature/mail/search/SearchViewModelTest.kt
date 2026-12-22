package app.damail.android.feature.mail.search

import app.damail.android.core.model.MailView
import app.damail.android.core.ui.navigation.MailFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchViewModelTest {
    @Test
    fun `somebody's mail over all mail is a search that runs right away`() {
        assertEquals("from:alice@example.com", openingQuery(MailFilter(view = MailView.All, query = "from:alice@example.com")))
        assertEquals("to:bob@example.com", openingQuery(MailFilter(view = MailView.All, query = "to:bob@example.com", title = "Bob")))
    }

    @Test
    fun `lists are a scope to search in`() {
        assertNull(openingQuery(MailFilter()))
        assertNull(openingQuery(MailFilter(view = MailView.All)))
        assertNull(openingQuery(MailFilter(view = MailView.All, query = "category:finance")))
        assertNull(openingQuery(MailFilter(view = MailView.All, query = "label:\"Client A\"")))
        assertNull(openingQuery(MailFilter(view = null, accountId = 1, query = "from:alice@example.com")))
        assertNull(openingQuery(MailFilter(view = MailView.Inbox, query = "from:alice@example.com")))
    }
}
