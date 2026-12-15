package app.damail.android.core.crash

import java.net.URLEncoder

/**
 * The prefilled "new issue" page on GitHub for a report. The body is cut so the whole URL stays under
 * what GitHub accepts (about 8 KB).
 */
object IssueLink {
    const val NEW_ISSUE = "https://github.com/linusxiong/DaMail_Android/issues/new"

    /** Whole-URL cap; GitHub answers 414 above roughly 8 KB. */
    const val MAX_URL_LENGTH = 7_000
    private const val MAX_TITLE = 120
    private const val CUT = "\n... (cut)\n"
    private const val FENCE = "```"

    fun url(report: CrashReport, redactor: Redactor = Redactor.Default): String {
        val safe = report.redacted(redactor)
        val prefix = NEW_ISSUE + "?title=" + encode(title(safe)) + "&body="
        return prefix + encode(body(ReportText.format(safe), MAX_URL_LENGTH - prefix.length))
    }

    fun title(report: CrashReport): String {
        val first = report.exceptions.firstOrNull()
        val message = first?.message?.lineSequence()?.firstOrNull()?.trim().orEmpty()
        val what = when (report.kind) {
            CrashKind.Anr -> "ANR"
            CrashKind.Native -> "Native crash ${first?.type.orEmpty()}".trim()
            CrashKind.Jvm -> "Crash: " + report.title
        }
        return (if (message.isEmpty() || report.kind == CrashKind.Anr) what else "$what: $message").take(MAX_TITLE)
    }

    /** The report in a code block, shortened (at a line break, never inside a surrogate pair) until its encoded form fits [budget]. */
    internal fun body(text: String, budget: Int): String {
        fun wrap(t: String) = "$FENCE\n$t\n$FENCE\n"
        if (encode(wrap(text)).length <= budget) return wrap(text)
        var low = 0
        var high = text.length
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (encode(wrap(text.take(mid) + CUT)).length <= budget) low = mid else high = mid - 1
        }
        var kept = text.take(low)
        if (kept.isNotEmpty() && kept.last().isHighSurrogate()) kept = kept.dropLast(1)
        kept = kept.substringBeforeLast('\n', kept)
        return wrap(kept + CUT)
    }

    // URLEncoder writes a space as "+", which GitHub also reads as a space; %20 is unambiguous.
    private fun encode(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
