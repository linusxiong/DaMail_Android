package app.damail.android.core.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InboxTabSpecTest {
    private val travel = InboxTabSpec("t", "Travel", InboxTabIcon.Calendar, InboxTabColor.Teal, setOf("shipping"), setOf(5L))

    @Test
    fun `a mail is in the tab of its category, or in none`() {
        assertEquals(TAB_TRANSACTIONS, DefaultInboxTabs.tabOf("finance", emptyList())?.id)
        assertNull(DefaultInboxTabs.tabOf("work", emptyList()))
        assertNull(DefaultInboxTabs.tabOf(null, listOf(5L)))
    }

    @Test
    fun `a label wins over the category, the first tab over the others`() {
        val tabs = DefaultInboxTabs.withTab(travel)
        assertEquals("t", tabs.tabOf("finance", listOf(5L))?.id)
        val both = tabs.withTab(InboxTabSpec("u", "Later", labels = setOf(6L)))
        assertEquals("t", both.tabOf(null, listOf(6L, 5L))?.id)
    }

    @Test
    fun `what a tab claims is taken from the others`() {
        val tabs = DefaultInboxTabs.withTab(travel)
        assertEquals(listOf(TAB_TRANSACTIONS, TAB_UPDATES, TAB_PROMOTIONS, "t"), tabs.map { it.id })
        assertEquals(setOf("finance"), tabs.first().categories)
        val taken = tabs.withTab(tabs.first().copy(labels = setOf(5L)))
        assertEquals(emptySet<Long>(), taken.last().labels)
        assertEquals(4, taken.size)
    }

    @Test
    fun `stored tabs come back, an empty list stays empty`() {
        val tabs = DefaultInboxTabs.withTab(travel)
        assertEquals(tabs, decodeInboxTabs(encodeInboxTabs(tabs)))
        assertEquals(emptyList<InboxTabSpec>(), decodeInboxTabs(encodeInboxTabs(emptyList())))
    }

    @Test
    fun `nothing stored or unreadable gives the defaults, an unknown icon only its default`() {
        assertEquals(DefaultInboxTabs, decodeInboxTabs(null))
        assertEquals(DefaultInboxTabs, decodeInboxTabs("{"))
        val later = decodeInboxTabs("""[{"id":"x","name":"X","icon":"Rocket","color":"Teal","new":1}]""")
        assertEquals(listOf(InboxTabSpec("x", "X", InboxTabIcon.Label, InboxTabColor.Teal)), later)
    }
}
