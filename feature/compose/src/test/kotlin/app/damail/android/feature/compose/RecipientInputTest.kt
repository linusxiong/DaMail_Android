package app.damail.android.feature.compose

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import app.damail.android.core.model.Address
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecipientInputTest {
    private val input = RecipientInput(TextFieldState())
    private var list: List<Address> = emptyList()

    /** Types one character at a time, as a keyboard does, and feeds every text back like the field's collector. */
    private fun type(text: String) = text.forEach { set(input.text.text.toString() + it) }

    private fun edit(text: String) {
        input.onEdit(input.text.text.toString(), text)
        input.text.setTextAndPlaceCursorAtEnd(text)
    }

    private fun set(text: String) {
        edit(text)
        input.onTyped(text, list)?.let { list = it }
        val after = input.text.text.toString()
        if (after != text) input.onTyped(after, list)?.let { list = it }
    }

    private val addresses get() = list.map { it.address }

    @Test
    fun `a separator turns the text into a chip and keeps what follows`() {
        type("ann@example.com,b")
        assertEquals(listOf("ann@example.com"), addresses)
        assertEquals("b", input.text.text.toString())
    }

    @Test
    fun `text that is not an address stays in the field marked as wrong until the next edit`() {
        type("nobody,")
        assertTrue(addresses.isEmpty())
        assertTrue(input.invalid)
        assertEquals("nobody", input.text.text.toString())
        type("@example.com")
        assertFalse(input.invalid)
        assertTrue(input.hasAddress)
    }

    @Test
    fun `a pasted list becomes chips at once, a completed word does not`() {
        set("ann@example.com; Bob <bob@example.com>")
        assertEquals(listOf("ann@example.com", "bob@example.com"), addresses)
        assertEquals("", input.text.text.toString())
        set("carol")
        assertFalse(input.invalid)
        assertEquals("carol", input.text.text.toString())
    }

    @Test
    fun `characters typed within one frame are not a paste`() {
        // The collector only sees the text of the last one; "ann@team.examp" alone would be a valid address.
        "ann@team.examp".forEach { edit(input.text.text.toString() + it) }
        assertNull(input.onTyped(input.text.text.toString(), list))
        type("le,")
        assertEquals(listOf("ann@team.example"), addresses)
    }

    @Test
    fun `a word the keyboard completes is not a paste, an address it fills in is`() {
        type("ann@example")
        set("ann@example.com")
        assertTrue(addresses.isEmpty())
        input.clear()
        set("ann@example.com")
        assertEquals(listOf("ann@example.com"), addresses)
    }

    @Test
    fun `an unfinished address counts as a recipient and is taken when the mail is sent`() {
        type("ann@exam")
        assertFalse(input.hasAddress)
        type("ple.com")
        assertTrue(input.hasAddress)
        assertEquals(listOf("ann@example.com"), input.commit(list)?.map { it.address })
        assertFalse(input.hasAddress)
        assertNull(input.commit(list))
    }

    @Test
    fun `an address that is already there does not report a change`() {
        list = listOf(Address(address = "ann@example.com"))
        type("Ann@Example.com")
        assertNull(input.commit(list))
        assertEquals("", input.text.text.toString())
    }
}
