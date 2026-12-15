package app.damail.android.core.crash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CrashStoreTest {
    private val dir = File(tempDir(), "crashes")
    private val store = CrashStore(dir)

    private fun r(n: Int) = report(id = n.toString().padStart(32, '0'), time = 1_000L * n)

    @Test
    fun `saved reports come back newest first with every field`() {
        store.save(r(1))
        store.save(r(3))
        store.save(r(2))
        assertEquals(listOf(3, 2, 1).map(::r), store.list())
        assertEquals(r(2), store.get(r(2).id))
    }

    @Test
    fun `only the newest ten are kept`() {
        (1..15).forEach { store.save(r(it)) }
        val kept = store.list()
        assertEquals(CrashStore.MAX_REPORTS, kept.size)
        assertEquals((15 downTo 6).map(::r), kept)
        assertNull(store.get(r(1).id))
    }

    @Test
    fun `saving the same report again replaces it`() {
        store.save(r(1))
        store.save(r(1).copy(status = ReportStatus.Sent, sentAtMillis = 5))
        assertEquals(1, store.list().size)
        assertEquals(ReportStatus.Sent, store.get(r(1).id)?.status)
    }

    @Test
    fun `a half-written or foreign file is skipped and removed`() {
        store.save(r(1))
        File(dir, "0000000000002-" + "b".repeat(32) + ".json").writeText("{\"id\":\"trunc")
        assertEquals(listOf(r(1)), store.list())
        assertEquals(1, dir.listFiles { f -> f.name.endsWith(".json") }!!.size)
    }

    @Test
    fun `delete and clear remove files`() {
        store.save(r(1))
        store.save(r(2))
        store.delete(r(1).id)
        assertEquals(listOf(r(2)), store.list())
        store.clear()
        assertTrue(store.list().isEmpty())
        store.delete("missing")
    }

    @Test
    fun `an unknown field from a newer version does not break reading`() {
        store.save(r(1))
        val file = dir.listFiles { f -> f.name.endsWith(".json") }!!.single()
        file.writeText(file.readText().replaceFirst("{", "{\"future\":1,"))
        assertEquals(listOf(r(1)), store.list())
    }
}
