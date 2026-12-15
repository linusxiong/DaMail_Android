package app.damail.android.core.crash

import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale

/**
 * Reports as one JSON file each in a private directory, newest [MAX_REPORTS] kept. Plain file I/O
 * and no coroutines or DI: the uncaught-exception handler writes through it while the process is dying.
 */
class CrashStore(private val dir: File) {
    /** Writes (or replaces) [report] atomically, then drops the oldest files beyond the limit. */
    fun save(report: CrashReport) = synchronized(Lock) {
        dir.mkdirs()
        val target = File(dir, "%013d-%s%s".format(Locale.ROOT, report.timeMillis, report.id, EXTENSION))
        val temp = File(dir, report.id + TEMP)
        temp.writeText(Format.encodeToString(CrashReport.serializer(), report))
        if (!temp.renameTo(target)) {
            target.delete()
            temp.renameTo(target)
        }
        prune()
    }

    /** All readable reports, newest first. Unreadable files (a write cut short) are deleted. */
    fun list(): List<CrashReport> = synchronized(Lock) {
        val files = dir.listFiles { f -> f.name.endsWith(EXTENSION) }.orEmpty()
        files.mapNotNull { read(it) }.sortedByDescending { it.timeMillis }
    }

    fun get(id: String): CrashReport? = synchronized(Lock) { find(id)?.let(::read) }

    fun delete(id: String) = synchronized(Lock) { find(id)?.delete().let { } }

    private fun find(id: String): File? = dir.listFiles { f -> f.name.endsWith("-$id$EXTENSION") }?.firstOrNull()

    fun clear() = synchronized(Lock) {
        dir.listFiles().orEmpty().forEach { it.delete() }
    }

    private fun read(file: File): CrashReport? = try {
        if (file.isFile) Format.decodeFromString(CrashReport.serializer(), file.readText()) else null
    } catch (_: Exception) {
        file.delete()
        null
    }

    private fun prune() {
        val reports = dir.listFiles { f -> f.name.endsWith(EXTENSION) }.orEmpty()
        if (reports.size <= MAX_REPORTS) return
        // Names start with the zero-padded crash time, so name order is age order.
        reports.sortedBy { it.name }.take(reports.size - MAX_REPORTS).forEach { it.delete() }
    }

    companion object {
        const val MAX_REPORTS = 10
        private const val EXTENSION = ".json"
        private const val TEMP = ".tmp"
        private val Lock = Any()
        private val Format = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}
