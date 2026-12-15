package app.damail.android.core.crash

import java.util.Locale

/** What a system trace boils down to: a headline, the crashing thread's frames and the text to show. */
internal class ParsedTrace(val type: String?, val message: String?, val thread: String?, val frames: List<StackFrame>, val text: String)

/** The ART thread dump taken for an ANR (plain text). */
internal object TraceText {
    private val frameLine = Regex("""^\s+at ([^\s(]+)\.([^.\s(]+)\((.*)\)\s*$""")

    fun fromText(bytes: ByteArray): ParsedTrace? {
        if (!looksLikeText(bytes)) return null
        return ParsedTrace(type = null, message = null, thread = null, frames = emptyList(), text = decode(bytes))
    }

    fun fromAnr(bytes: ByteArray): ParsedTrace? {
        if (!looksLikeText(bytes)) return null
        val text = condenseAnr(decode(bytes, MAX_RAW))
        return ParsedTrace(type = null, message = null, thread = "main", frames = mainThreadFrames(text), text = text.take(MAX_TRACE))
    }

    /**
     * What is worth reading in an ART thread dump: the process line and the `DALVIK THREADS` section with
     * each thread's stack, `main` first. The GC timings, class loader and library lists before it, and the
     * `| ...` lines of thread bookkeeping are dropped.
     */
    fun condenseAnr(text: String): String {
        val start = text.indexOf("DALVIK THREADS")
        if (start < 0) return text
        val head = text.lineSequence().take(HEADER_SCAN_LINES).filter { it.startsWith("----- pid") || it.startsWith("Cmd line") }
        val lines = text.substring(start).lineSequence().filterNot { it.startsWith("  | ") }.toMutableList()
        // The thread that did not answer goes first, so a size cap never cuts it off behind the system's helper threads.
        val from = lines.indexOfFirst { it.startsWith("\"main\" ") }
        if (from > 1) {
            val end = lines.subList(from, lines.size).indexOfFirst { it.isBlank() }.let { if (it < 0) lines.size else from + it + 1 }
            val block = ArrayList(lines.subList(from, end))
            if (block.lastOrNull()?.isBlank() != true) block += ""
            lines.subList(from, end).clear()
            lines.addAll(1, block)
        }
        return (head + lines).joinToString("\n")
    }

    /** Frames of the `"main"` thread, innermost first (the order of `Throwable.getStackTrace`). */
    fun mainThreadFrames(text: String): List<StackFrame> {
        val lines = text.lineSequence().iterator()
        while (lines.hasNext()) {
            if (lines.next().startsWith("\"main\" ")) break
        }
        val frames = ArrayList<StackFrame>()
        while (lines.hasNext() && frames.size < ReportBuilder.MAX_FRAMES) {
            val line = lines.next()
            if (line.startsWith("\"")) break
            val m = frameLine.matchEntire(line) ?: continue
            frames += frame(m.groupValues[1], m.groupValues[2], m.groupValues[3])
        }
        return frames
    }

    private fun frame(cls: String, method: String, where: String): StackFrame {
        val native = where.startsWith("Native method")
        val file = where.substringBefore(':').takeIf { !native && it.isNotBlank() && !it.startsWith("Unknown") }
        val line = where.substringAfter(':', "").toIntOrNull() ?: 0
        return StackFrame(module = cls, function = method, file = file, line = line, native = native)
    }

    private fun decode(bytes: ByteArray, max: Int = MAX_TRACE): String = String(bytes, Charsets.UTF_8).take(max)

    private const val MAX_RAW = 400_000
    private const val HEADER_SCAN_LINES = 6

    private fun looksLikeText(bytes: ByteArray): Boolean {
        val sample = bytes.take(512)
        if (sample.isEmpty()) return false
        return sample.count { it in 32..126 || it == 10.toByte() || it == 9.toByte() || it == 13.toByte() } * 10 >= sample.size * 9
    }
}

/**
 * The protobuf tombstone Android 12+ stores for native crashes. Only a whitelist of fields is read
 * (signal, abort message, causes and the crashing thread's backtrace): the rest of a tombstone holds
 * logcat tails and memory dumps, which must never reach a report. A truncated file yields what came
 * before the cut.
 */
internal object NativeTombstone {
    // Field numbers of system/core/debuggerd/proto/tombstone.proto.
    private const val PID = 5
    private const val TID = 6
    private const val SIGNAL = 10
    private const val ABORT_MESSAGE = 14
    private const val CAUSES = 15
    private const val THREADS = 16

    fun parse(bytes: ByteArray): ParsedTrace? {
        if (bytes.isEmpty() || bytes[0] == '*'.code.toByte() || bytes[0] == '-'.code.toByte()) return null
        val top = Proto.parse(bytes)
        var pid = 0L
        var tid = 0L
        var signal: Signal? = null
        var abort: String? = null
        val causes = ArrayList<String>()
        val threads = LinkedHashMap<Long, TombThread>()
        for (f in top) {
            when (f.number) {
                PID -> pid = f.value

                TID -> tid = f.value

                SIGNAL -> if (f.wire == 2) signal = signal(bytes, f)

                ABORT_MESSAGE -> if (f.wire == 2) abort = Proto.string(bytes, f)

                CAUSES -> if (f.wire ==
                    2
                ) {
                    Proto.parse(bytes, f.start, f.end).firstOrNull { it.number == 1 }?.let { causes += Proto.string(bytes, it) }
                }

                THREADS -> if (f.wire == 2) thread(bytes, f)?.let { threads[it.first] = it.second }
            }
        }
        if (signal == null && pid == 0L && threads.isEmpty()) return null
        val crashing = threads[tid] ?: threads.values.firstOrNull()
        val headline = signal?.let { "Signal ${it.number} (${it.name}), code ${it.code} (${it.codeName})" }
        val text = buildString {
            if (pid !=
                0L
            ) {
                append(
                    "pid: ",
                ).append(pid).append(", tid: ").append(tid).append(", name: ").append(crashing?.name.orEmpty()).append('\n')
            }
            headline?.let { append(it).append('\n') }
            abort?.takeIf { it.isNotBlank() }?.let { append("Abort message: ").append(it).append('\n') }
            causes.forEach { append("Cause: ").append(it).append('\n') }
            if (crashing != null && crashing.frames.isNotEmpty()) {
                append("backtrace:\n")
                crashing.frames.forEachIndexed { i, fr ->
                    append(
                        "    #",
                    ).append(String.format(Locale.ROOT, "%02d", i)).append(" pc ").append(String.format(Locale.ROOT, "%016x", fr.pc))
                        .append("  ").append(fr.file.ifEmpty { "<unknown>" })
                    if (fr.function.isNotEmpty()) append(" (").append(fr.function).append("+").append(fr.offset).append(')')
                    append('\n')
                }
            }
        }.take(MAX_TRACE)
        val frames = crashing?.frames.orEmpty().take(ReportBuilder.MAX_FRAMES).map {
            StackFrame(module = it.file.ifEmpty { null }, function = it.function.ifEmpty { null }, native = true)
        }
        return ParsedTrace(
            type = signal?.name?.takeIf { it.isNotBlank() },
            message = listOfNotNull(headline, abort?.takeIf { it.isNotBlank() }).joinToString(": ").ifEmpty { null },
            thread = crashing?.name?.takeIf { it.isNotBlank() },
            frames = frames,
            text = text,
        )
    }

    private class Signal(val number: Long, val name: String, val code: Long, val codeName: String)

    private class TombFrame(val pc: Long, val function: String, val offset: Long, val file: String)

    private class TombThread(val name: String, val frames: List<TombFrame>)

    private fun signal(bytes: ByteArray, f: ProtoField): Signal {
        var number = 0L
        var name = ""
        var code = 0L
        var codeName = ""
        for (s in Proto.parse(bytes, f.start, f.end)) {
            when (s.number) {
                1 -> number = s.value
                2 -> name = Proto.string(bytes, s)
                3 -> code = s.value
                4 -> codeName = Proto.string(bytes, s)
            }
        }
        return Signal(number, name, code, codeName)
    }

    /** One `map<uint32, Thread>` entry: key = 1, value = 2. */
    private fun thread(bytes: ByteArray, entry: ProtoField): Pair<Long, TombThread>? {
        var key = 0L
        var thread: TombThread? = null
        for (e in Proto.parse(bytes, entry.start, entry.end)) {
            when {
                e.number == 1 && e.wire == 0 -> key = e.value
                e.number == 2 && e.wire == 2 -> thread = readThread(bytes, e)
            }
        }
        return thread?.let { key to it }
    }

    private fun readThread(bytes: ByteArray, f: ProtoField): TombThread {
        var name = ""
        val frames = ArrayList<TombFrame>()
        for (t in Proto.parse(bytes, f.start, f.end)) {
            when {
                t.number == 2 && t.wire == 2 -> name = Proto.string(bytes, t)
                t.number == 4 && t.wire == 2 -> frames += frame(bytes, t)
            }
        }
        return TombThread(name, frames)
    }

    private fun frame(bytes: ByteArray, f: ProtoField): TombFrame {
        var pc = 0L
        var function = ""
        var offset = 0L
        var file = ""
        for (x in Proto.parse(bytes, f.start, f.end)) {
            when (x.number) {
                1 -> pc = x.value
                4 -> function = Proto.string(bytes, x)
                5 -> offset = x.value
                6 -> file = Proto.string(bytes, x)
            }
        }
        return TombFrame(pc, function, offset, file)
    }
}

internal class ProtoField(val number: Int, val wire: Int, val value: Long, val start: Int, val end: Int)

/** Just enough protobuf wire format to walk a message: varints, length-delimited fields, skipped fixed widths. */
internal object Proto {
    /** The fields of the message in `bytes[from, to)`. Stops quietly at truncated or malformed input. */
    fun parse(bytes: ByteArray, from: Int = 0, to: Int = bytes.size): List<ProtoField> {
        val out = ArrayList<ProtoField>()
        var pos = from
        while (pos < to) {
            val tag = varint(bytes, pos, to) ?: break
            pos = tag.second
            val number = (tag.first ushr 3).toInt()
            when ((tag.first and 7).toInt()) {
                0 -> {
                    val v = varint(bytes, pos, to) ?: break
                    out += ProtoField(number, 0, v.first, 0, 0)
                    pos = v.second
                }

                1 -> pos += 8

                2 -> {
                    val len = varint(bytes, pos, to) ?: break
                    val start = len.second
                    val end = start + len.first
                    if (len.first < 0 || end > to) break
                    out += ProtoField(number, 2, 0, start, end.toInt())
                    pos = end.toInt()
                }

                5 -> pos += 4

                else -> break
            }
        }
        return out
    }

    fun string(bytes: ByteArray, f: ProtoField): String = String(bytes, f.start, f.end - f.start, Charsets.UTF_8)

    private fun varint(bytes: ByteArray, from: Int, to: Int): Pair<Long, Int>? {
        var result = 0L
        var shift = 0
        var pos = from
        while (pos < to && shift < 64) {
            val b = bytes[pos++].toInt()
            result = result or ((b and 0x7f).toLong() shl shift)
            if (b and 0x80 == 0) return result to pos
            shift += 7
        }
        return null
    }
}
