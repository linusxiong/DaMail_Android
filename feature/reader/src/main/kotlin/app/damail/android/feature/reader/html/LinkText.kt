package app.damail.android.feature.reader.html

/** Link detection for plain-text bodies: http(s) URLs, without the sentence punctuation that follows them. */
object LinkText {
    private val URL = Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE)
    private const val TRAILING = ".,;:!?)]}'\"…"

    /** Ranges of URLs in [text]. */
    fun ranges(text: String): List<IntRange> = URL.findAll(text).mapNotNull { m ->
        val start = m.range.first
        var end = m.range.last
        while (end > start) {
            val c = text[end]
            if (c !in TRAILING) break
            // A closing parenthesis that balances one inside the URL belongs to it (Wikipedia style links).
            if (c == ')' && text.substring(start, end).contains('(')) break
            end--
        }
        (start..end).takeIf { end - start >= MIN_LENGTH }
    }.toList()

    private const val MIN_LENGTH = "https://x".length - 1
}
