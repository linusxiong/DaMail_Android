package app.damail.android.feature.mail.search

import app.damail.android.core.model.AccountSummary
import app.damail.android.core.model.MailCategory
import app.damail.android.feature.mail.data.MailNav
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SuggestionsTest {
    private val nav =
        MailNav(
            accounts = listOf(AccountSummary(id = 1, name = "Work", email = "work@example.com")),
            categories = listOf(MailCategory("finance", name = "账单财务", color = "gold"), MailCategory("work", name = "工作")),
            ready = true,
        )

    @Test
    fun `blank input offers recent searches and quick filters`() {
        val groups = suggestions("", 0, SearchLang.Zh, nav, listOf("from:a"))
        assertEquals(listOf(GroupKind.Recent, GroupKind.Quick), groups.map { it.kind })
        assertEquals("from:a", groups[0].items.single().insert)
        assertEquals(QuickFilters, groups[1].items.map { it.insert })
    }

    @Test
    fun `quick filter already in the query is marked on, recent searches only for an empty field`() {
        val groups = suggestions("未读 ", 3, SearchLang.Zh, nav, listOf("from:a"))
        assertEquals(listOf(GroupKind.Quick), groups.map { it.kind })
        assertEquals(listOf("is:unread"), groups[0].items.filter { it.on }.map { it.insert })
    }

    @Test
    fun `typing a word suggests condition names in that language`() {
        val groups = suggestions("发", 1, SearchLang.Zh, nav, emptyList())
        assertEquals(GroupKind.Keys, groups.single().kind)
        assertEquals("发件人:", groups.single().items.first().insert)
        assertEquals("from:", groups.single().items.first().canonical)
    }

    @Test
    fun `negated words keep the minus`() {
        val items = suggestions("-fr", 3, SearchLang.En, nav, emptyList()).single().items
        assertEquals("-from:", items.first().insert)
    }

    @Test
    fun `category values come from the server list in the spelling of the prefix`() {
        val input = "分类:账"
        val items = suggestions(input, input.length, SearchLang.Zh, nav, emptyList()).single().items
        assertEquals(listOf("finance"), items.map { it.canonical })
        assertEquals("分类:账单", items.single().insert)
        assertEquals("账单财务", items.single().label)

        val english = "category:wo"
        val en = suggestions(english, english.length, SearchLang.En, nav, emptyList()).single().items
        assertEquals("category:work", en.single().insert)
    }

    @Test
    fun `account and status values`() {
        val acc = suggestions("account:wor", 11, SearchLang.En, nav, emptyList()).single().items.single()
        assertEquals("account:work@example.com", acc.insert)
        val flags = suggestions("is:un", 5, SearchLang.En, nav, emptyList()).single().items
        assertEquals(listOf("is:unread"), flags.map { it.insert })
    }

    @Test
    fun `unclosed quote and unknown prefixes give nothing`() {
        assertTrue(suggestions("\"季度 预", 5, SearchLang.Zh, nav, emptyList()).isEmpty())
        assertTrue(suggestions("foo:bar", 7, SearchLang.En, nav, emptyList()).isEmpty())
    }

    @Test
    fun `the typed text can be run as it is, or its word as a sender or in the subject`() {
        assertNull(wordSearches("", 0))
        assertNull(wordSearches("invoice ", 8))
        assertNull(wordSearches("from:", 5))
        assertNull(wordSearches("发件人：", 4))
        val items = wordSearches("未读 发票", 5)!!.items
        assertEquals(listOf("未读 发票", "未读 from:发票", "未读 subject:发票"), items.map { it.insert })
        assertEquals(listOf("", "from", "subject"), items.map { it.canonical })
    }

    @Test
    fun `a word that is a condition, negated or quoted is only offered as it is`() {
        listOf("未读", "from:alice", "-invoice", "\"季度 预").forEach { input ->
            assertEquals(input, listOf(input), wordSearches(input, input.length)!!.items.map { it.insert })
        }
    }
}
