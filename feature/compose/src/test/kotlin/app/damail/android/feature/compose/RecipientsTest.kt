package app.damail.android.feature.compose

import app.damail.android.core.model.Address
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecipientsTest {
    @Test
    fun `parses a pasted list with names and bare addresses`() {
        val parsed = Recipients.parse("Name <a@example.com>, c@example.com")
        assertEquals(listOf(Address(name = "Name", address = "a@example.com"), Address(address = "c@example.com")), parsed.addresses)
        assertTrue(parsed.rejected.isEmpty())
    }

    @Test
    fun `keeps commas inside quoted names`() {
        val parsed = Recipients.parse("\"Doe, Jane\" <jane@example.com>; bob@local.test")
        assertEquals("Doe, Jane", parsed.addresses[0].name)
        assertEquals("jane@example.com", parsed.addresses[0].address)
        assertEquals("bob@local.test", parsed.addresses[1].address)
    }

    @Test
    fun `accepts semicolons newlines and fullwidth separators`() {
        val parsed = Recipients.parse("a@example.com；b@example.com，c@example.com\nd@example.com")
        assertEquals(listOf("a@example.com", "b@example.com", "c@example.com", "d@example.com"), parsed.addresses.map { it.address })
    }

    @Test
    fun `drops duplicates ignoring case and keeps the first spelling`() {
        val parsed = Recipients.parse("Ann <Ann@Example.com>, ann@example.com")
        assertEquals(1, parsed.addresses.size)
        assertEquals("Ann", parsed.addresses[0].name)
    }

    @Test
    fun `reports tokens that are not addresses instead of dropping them`() {
        val parsed = Recipients.parse("good@example.com, nobody, x@y, <broken")
        assertEquals(listOf("good@example.com"), parsed.addresses.map { it.address })
        assertEquals(listOf("nobody", "x@y", "<broken"), parsed.rejected)
    }

    @Test
    fun `strips a mailto prefix and angle brackets`() {
        assertEquals("a@example.com", Recipients.parse("mailto:a@example.com").addresses.single().address)
        assertEquals("a@example.com", Recipients.parse("<a@example.com>").addresses.single().address)
    }

    @Test
    fun `a name equal to the address is not kept as a name`() {
        assertNull(Recipients.parse("a@example.com <a@example.com>").addresses.single().name)
    }

    @Test
    fun `validation follows the server rule`() {
        assertTrue(Recipients.isValid("first.last+tag@sub.example.com"))
        assertFalse(Recipients.isValid("a@example"))
        assertFalse(Recipients.isValid("a@@example.com"))
        assertFalse(Recipients.isValid(".a@example.com"))
        assertFalse(Recipients.isValid("a..b@example.com"))
        assertFalse(Recipients.isValid("a b@example.com"))
        assertFalse(Recipients.isValid("用户@example.com"))
    }

    @Test
    fun `split cuts typed input at the last separator`() {
        val split = Recipients.split("a@example.com, b@exa")!!
        assertEquals("a@example.com", split.committed)
        assertEquals(" b@exa", split.rest)
        assertNull(Recipients.split("a@exam"))
    }

    @Test
    fun `split ignores separators inside quotes and angle brackets`() {
        assertNull(Recipients.split("\"Doe, Jane"))
        assertNull(Recipients.split("Jane <a@example.com"))
        assertEquals("\"Doe, Jane\" <a@example.com>", Recipients.split("\"Doe, Jane\" <a@example.com>,")!!.committed)
    }

    @Test
    fun `merge skips addresses that are already chips`() {
        val existing = listOf(Address(address = "a@example.com"))
        val merged = Recipients.merge(existing, listOf(Address(address = "A@Example.com"), Address(address = "b@example.com")))
        assertEquals(listOf("a@example.com", "b@example.com"), merged.map { it.address })
        assertTrue(Recipients.merge(existing, emptyList()) === existing)
    }

    @Test
    fun `contact suggestions keep the real name, not the local alias`() {
        val chip = Recipients.fromContact(Address(name = "Real Name", address = "r@example.com", alias = "Boss"))!!
        assertEquals(Address(name = "Real Name", address = "r@example.com"), chip)
        assertEquals("Boss", Recipients.label(Address(name = "Real Name", address = "r@example.com", alias = "Boss")))
        assertNull(Recipients.fromContact(Address(address = "not an address")))
    }

    @Test
    fun `display shows the name only when it adds information`() {
        assertEquals("Ann <a@example.com>", Recipients.display(Address(name = "Ann", address = "a@example.com")))
        assertEquals("a@example.com", Recipients.display(Address(name = "a@example.com", address = "a@example.com")))
    }
}
