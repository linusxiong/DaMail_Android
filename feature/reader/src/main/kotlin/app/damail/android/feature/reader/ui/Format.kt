package app.damail.android.feature.reader.ui

import androidx.compose.ui.graphics.Color
import java.util.Locale

/** Human-readable file size: `512 B`, `1.5 KB`, `3.2 MB`. */
internal fun formatSize(bytes: Long, locale: Locale = Locale.getDefault()): String = when {
    bytes < KB -> "$bytes B"
    bytes < MB -> String.format(locale, "%.1f KB", bytes / KB.toDouble())
    else -> String.format(locale, "%.1f MB", bytes / MB.toDouble())
}

private const val KB = 1024L
private const val MB = 1024L * 1024L

/**
 * Color for a label or category. The server sends either a preset name (the web's palette) or a
 * `#rrggbb` value; anything else is a neutral gray.
 */
internal fun namedColor(name: String?, fallback: Color): Color {
    if (name.isNullOrBlank()) return fallback
    if (name.startsWith("#")) return hexColor(name.drop(1)) ?: fallback
    return PRESETS[name.lowercase()] ?: fallback
}

/** `rrggbb` or `aarrggbb`. */
private fun hexColor(hex: String): Color? {
    val value = hex.toLongOrNull(HEX_RADIX) ?: return null
    return when (hex.length) {
        RGB_DIGITS -> Color((OPAQUE or value).toInt())
        ARGB_DIGITS -> Color(value.toInt())
        else -> null
    }
}

private const val HEX_RADIX = 16
private const val RGB_DIGITS = 6
private const val ARGB_DIGITS = 8
private const val OPAQUE = 0xFF000000L

private val PRESETS =
    mapOf(
        "red" to Color(0xFFF5222D),
        "blue" to Color(0xFF1677FF),
        "green" to Color(0xFF52C41A),
        "orange" to Color(0xFFFA8C16),
        "purple" to Color(0xFF722ED1),
        "cyan" to Color(0xFF13A8A8),
        "magenta" to Color(0xFFEB2F96),
        "gold" to Color(0xFFD48806),
        "geekblue" to Color(0xFF2F54EB),
        "volcano" to Color(0xFFFA541C),
        "lime" to Color(0xFF7CB305),
    )

/** Built-in categories and the colors the web shows them in. */
internal val CATEGORY_COLORS =
    mapOf(
        "important" to "red",
        "work" to "blue",
        "personal" to "green",
        "finance" to "gold",
        "verification" to "purple",
        "shipping" to "cyan",
        "social" to "geekblue",
    )

/** A label's name in the app language (`zh-CN` or `en`), falling back to the name the server stores. */
internal fun localizedName(names: Map<String, String>, fallback: String, locale: Locale = Locale.getDefault()): String =
    names[if (locale.language == "zh") "zh-CN" else "en"]?.takeIf { it.isNotBlank() } ?: fallback

private val WHITESPACE = Regex("""\s+""")

/**
 * One-line preview of a message for collapsed rows: the text part, or tag-stripped HTML when there is none. Only the
 * beginning is looked at: this runs on the main thread, for every folded message of a conversation at once.
 */
internal fun snippetOf(text: String?, html: String?, max: Int = 160): String {
    val start = text?.indexOfFirst { !it.isWhitespace() } ?: -1
    val source = if (text != null &&
        start >= 0
    ) {
        text.substring(start, minOf(text.length, start + SNIPPET_SOURCE))
    } else {
        withoutTags(html.orEmpty())
    }
    return source.replace(WHITESPACE, " ").trim().take(max)
}

/** A `<` that nothing closes is text, and nothing after it needs another look. */
private fun withoutTags(html: String): String = buildString {
    val end = minOf(html.length, SNIPPET_SOURCE)
    var at = 0
    while (at < end) {
        val open = html.indexOf('<', at).takeIf { it in 0 until end } ?: end
        append(html, at, open)
        val close = if (open < end) html.indexOf('>', open) else -1
        if (close !in 0 until end) {
            append(html, open, end)
            break
        }
        append(' ')
        at = close + 1
    }
}

private const val SNIPPET_SOURCE = 4000
