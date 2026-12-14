package app.damail.android.feature.settings.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WebPagesTest {
    private val pages = WebGroups.flatMap { it.pages }

    @Test
    fun `every page is an absolute web path and listed once`() {
        assertTrue(pages.isNotEmpty())
        assertTrue(pages.all { it.path.startsWith("/") && " " !in it.path && "?" !in it.path })
        assertEquals(pages.size, pages.map { it.path }.toSet().size)
        assertEquals(WebGroups.size, WebGroups.map { it.id }.toSet().size)
    }

    @Test
    fun `account management is reachable`() {
        assertTrue(pages.any { it.path == "/settings/accounts" })
    }
}
