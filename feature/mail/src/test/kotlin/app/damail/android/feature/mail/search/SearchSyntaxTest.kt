package app.damail.android.feature.mail.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Port of web/test/search.test.ts: the same inputs must reach the server as the same syntax. */
class SearchSyntaxTest {
    @Test
    fun `chinese spellings become english syntax`() {
        assertEquals("from:amazon is:unread category:finance 发票", normalizeQuery(" 发件人:amazon  未读 分类:账单 发票 "))
        assertEquals("priority:high is:needs-reply has:code -广告", normalizeQuery("优先级:高 需回复 有验证码 -广告"))
        assertEquals("is:risky is:dangerous is:suspicious", normalizeQuery("有风险 危险邮件 可疑邮件"))
        assertEquals("有风险 -危险邮件", localizeQuery("is:risky -is:dangerous", SearchLang.Zh))
        assertEquals("folder:sent label:\"客户 A\"", normalizeQuery("文件夹：已发送 标签:\"客户 A\""))
    }

    @Test
    fun `flagged mail is found by its old and its new chinese name`() {
        assertEquals("is:starred is:starred", normalizeQuery("星标 旗标"))
        assertEquals("旗标", localizeQuery("is:starred", SearchLang.Zh))
        assertEquals("is:starred", localizeQuery("is:starred", SearchLang.En))
    }

    @Test
    fun `date shortcuts`() {
        assertEquals("after:today after:7d after:30d", normalizeQuery("今天 近7天 近30天"))
        assertEquals("after:3m before:yesterday after:2w after:2026-10-01", normalizeQuery("之后:3个月 之前:昨天 之后:2周 之后:2026-10-01"))
    }

    @Test
    fun `english prefixes take chinese values and quotes stay`() {
        assertEquals("category:finance \"未读 邮件\" 10:30", normalizeQuery("category:账单 \"未读 邮件\" 10:30"))
    }

    @Test
    fun `english syntax passes through unchanged`() {
        val q = "from:amazon -is:answered after:7d label:work"
        assertEquals(q, normalizeQuery(q))
        assertEquals("", normalizeQuery("   "))
    }

    @Test
    fun `localized form converts back to the original`() {
        val samples =
            listOf(
                "from:amazon is:unread category:finance 发票",
                "priority:high is:needs-reply -is:answered has:code",
                "folder:sent label:\"客户 A\" -label:旧 after:7d before:today",
                "after:2026-10-01 to:bob \"exact phrase\" -spam",
            )
        assertEquals("发件人:amazon 未读 分类:账单 发票", localizeQuery(samples[0], SearchLang.Zh))
        assertEquals("优先级:高 需回复 -已回复 有验证码", localizeQuery(samples[1], SearchLang.Zh))
        assertEquals("文件夹:已发送 标签:\"客户 A\" -标签:旧 近7天 之前:今天", localizeQuery(samples[2], SearchLang.Zh))
        assertEquals(samples[0], localizeQuery(samples[0], SearchLang.En))
        samples.forEach { assertEquals(it, normalizeQuery(localizeQuery(it, SearchLang.Zh))) }
    }

    @Test
    fun `tokenize splits words, negation and quoted values`() {
        val list = tokenize("-from:\"A B\" 未读 word")
        assertEquals(
            listOf(
                listOf("-from:\"A B\"", true, "from", "A B"),
                listOf("未读", false, null, "未读"),
                listOf("word", false, null, "word"),
            ),
            list.map { listOf(it.text, it.neg, it.key, it.value) },
        )
        assertEquals("from", tokenize("发件人:张三")[0].key)
    }

    @Test
    fun `remove and toggle conditions`() {
        assertEquals("from:a b", removeToken("from:a is:unread b", 1))
        assertEquals("from:a is:unread", toggleToken("发件人:a", "is:unread"))
        assertEquals("from:a", toggleToken("发件人:a 未读", "is:unread"))
        assertEquals("after:today", toggleToken("", "after:today"))
        assertTrue(hasToken("未读", "is:unread"))
        assertFalse(hasToken("-未读", "is:unread"))
    }

    @Test
    fun `word under the cursor`() {
        val input = "未读 发件人:ama"
        val w = wordAt(input, input.length)
        assertEquals("发件人:ama", w.text)
        assertEquals("from", w.key)
        assertEquals("ama", w.value)
        assertEquals("", wordAt("未读 ", 3).text)
        assertTrue(wordAt("\"季度 预", 5).inQuote)
        assertTrue(wordAt("-from:", 6).neg)
    }

    @Test
    fun `completing a prefix adds no space, completing a condition does`() {
        assertEquals(Replacement("未读 分类:", 6), replaceWord("未读 分", 3, 4, "分类:"))
        assertEquals(Replacement("分类:账单 发票", 6), replaceWord("分类: 发票", 0, 3, "分类:账单"))
        assertEquals(Replacement("发票 未读 ", 6), replaceWord("发票", 2, 2, "未读"))
    }

    @Test
    fun `condition suggestions follow the language typed`() {
        assertEquals("分类:", keyOptions("分")[0].insert)
        assertTrue(keyOptions("未").any { it.insert == "未读" })
        assertEquals("今天", keyOptions("今")[0].insert)
        assertEquals("from:", keyOptions("fr")[0].insert)
        assertTrue(keyOptions("unr").any { it.insert == "is:unread" })
        assertTrue(keyOptions("att").any { it.insert == "has:attachment" })
        assertTrue(keyOptions("未读").none { it.insert == "未读" })
    }

    @Test
    fun `value spelling`() {
        assertEquals("账单", valueSpelling("category", "finance", SearchLang.Zh))
        assertEquals("finance", valueSpelling("category", "finance", SearchLang.En))
        assertEquals("7天", valueSpelling("after", "7d", SearchLang.Zh))
        assertEquals("\"客户 A\"", valueSpelling("label", "客户 A", SearchLang.Zh))
    }

    @Test
    fun `fixed navigation queries round trip`() {
        assertEquals("category:work", categoryQuery("work"))
        assertEquals("work", categoryOfQuery("category:work"))
        assertNull(categoryOfQuery("category:work is:unread"))
        assertEquals("label:\"客户 A\"", labelQuery("客户 A"))
        assertEquals("客户 A", labelOfQuery("label:\"客户 A\""))
        assertEquals("work", labelOfQuery("label:work"))
        assertNull(labelOfQuery(null))
    }

    @Test
    fun `conditions of a query, but not a lone word`() {
        assertEquals(emptyList<Condition>(), conditionsOf("invoice", SearchLang.Zh))
        assertEquals(emptyList<Condition>(), conditionsOf("", SearchLang.Zh))
        assertEquals(listOf(Condition(0, "未读")), conditionsOf("is:unread", SearchLang.Zh))
        assertEquals(listOf(Condition(0, "发件人:amazon"), Condition(1, "发票")), conditionsOf("from:amazon 发票", SearchLang.Zh))
    }
}
