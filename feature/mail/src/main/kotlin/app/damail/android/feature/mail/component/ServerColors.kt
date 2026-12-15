package app.damail.android.feature.mail.component

import androidx.compose.ui.graphics.Color

/**
 * Category and label colors come from the server as Ant Design preset names (`blue`, `volcano`, …);
 * mailbox colors are `#rrggbb`. Parsed once per value.
 */
internal object ServerColors {
    private val presets =
        mapOf(
            "red" to Color(0xFFF5222D),
            "volcano" to Color(0xFFFA541C),
            "orange" to Color(0xFFFA8C16),
            "gold" to Color(0xFFFAAD14),
            "yellow" to Color(0xFFFADB14),
            "lime" to Color(0xFFA0D911),
            "green" to Color(0xFF52C41A),
            "cyan" to Color(0xFF13C2C2),
            "blue" to Color(0xFF1677FF),
            "geekblue" to Color(0xFF2F54EB),
            "purple" to Color(0xFF722ED1),
            "magenta" to Color(0xFFEB2F96),
            "default" to Color(0xFF8C8C8C),
        )
    private val accountPalette =
        listOf(
            Color(0xFF1677FF),
            Color(0xFF13A8A8),
            Color(0xFF722ED1),
            Color(0xFFEB2F96),
            Color(0xFFFA8C16),
            Color(0xFF52C41A),
            Color(0xFF2F54EB),
            Color(0xFFFA541C),
        )

    /** A preset name or `#rrggbb`; [fallback] for anything else. */
    fun parse(value: String?, fallback: Color = presets.getValue("default")): Color = parseOrNull(value) ?: fallback

    /** The same, null for a missing or unknown value (the caller falls back to a theme color). */
    fun parseOrNull(value: String?): Color? {
        if (value.isNullOrBlank()) return null
        presets[value.lowercase()]?.let { return it }
        if (value.startsWith("#") && value.length == 7) {
            val rgb = value.substring(1).toLongOrNull(16) ?: return null
            return Color((rgb or 0xFF000000L).toInt())
        }
        return null
    }

    /** The mailbox's own color, or a stable one derived from its id. */
    fun forAccount(id: Long, color: String?): Color = parse(color, accountPalette[Math.floorMod(id, accountPalette.size.toLong()).toInt()])
}
