package app.damail.android.feature.reader.html

/**
 * How a message's HTML sits on the page (ADR 0028).
 *
 * [designed]: the sender drew the whole page (layout tables, a fixed-width container, page backgrounds, or just a
 * picture), so it runs from screen edge to screen edge. Otherwise it is written text and keeps the reading margin.
 *
 * [viewportWidth]: CSS width to lay the document out at, or null for the screen's own. A 600 px design is laid out at
 * 600 px and scaled to the screen, so what the sender made "100 %" wide spans the screen too instead of a part of it.
 *
 * [colored]: some background in it is not white. When none is, white means "paper" and the page may show through.
 */
data class MailLayout(val designed: Boolean, val viewportWidth: Int? = null, val colored: Boolean = false) {
    companion object {
        /** Side and top margin of written text, in CSS pixels; the plain-text body uses the same. */
        const val TEXT_MARGIN = 16
        const val TEXT_MARGIN_VERTICAL = 8
    }
}

/**
 * One pass over the markup of a mail that answers [MailLayout]. Hostile mail is arbitrary text, so the scan only moves
 * forward: a tag that never closes is skipped whole after [MAX_TAG] characters, an unclosed comment ends the scan, and
 * the attribute regexes run on one tag at a time with bounded quantifiers. At most [MAX_SCAN] characters are looked at.
 *
 * What counts is what stands **before the first visible text**: a mail that opens with a layout table is a design, a
 * reply that quotes one further down is still a letter. Hidden preview text and Outlook-only comments are ignored.
 */
internal class LayoutScanner(private val html: String) {
    private val end = minOf(html.length, MAX_SCAN)
    private var pos = 0

    /** The element whose subtree is invisible, and how many of the same name are open inside it. */
    private var hiddenTag: String? = null
    private var hiddenDepth = 0

    private var tables = 0
    private var divs = 0

    /** Value of [divs] just outside the outermost container div; -1 while none is open. */
    private var containerDiv = -1

    // What the elements in front of the first visible text looked like.
    private var textSeen = false
    private var layoutTable = false
    private var dataTable = false
    private var nestedTable = false
    private var centered = false
    private var coloredPage = false
    private var inset = false
    private var declaredWidth = 0
    private var fluidWidth = 0
    private var outerWidth = 0

    // The whole document.
    private var widest = 0
    private var insideText = 0
    private var outsideText = 0
    private var widestImage = 0
    private var responsive = false
    private var colored = false

    fun scan(): MailLayout {
        while (pos < end) {
            val lt = html.indexOf('<', pos)
            val stop = if (lt < 0 || lt > end) end else lt
            text(pos, stop)
            if (stop >= end) break
            pos = stop
            markup()
        }
        val designed = isDesigned()
        // What lies beyond the scan is unknown, so it counts as colored.
        return MailLayout(designed, viewportWidth(designed), colored || html.length > MAX_SCAN)
    }

    private fun isDesigned(): Boolean {
        if (!textSeen) return widestImage >= PICTURE_WIDTH
        // A letter that merely starts with a banner table ("external sender"): most of its text stands outside.
        if (outsideText >= OUTSIDE_TEXT && outsideText * OUTSIDE_SHARE > insideText + outsideText) return false
        if (dataTable && !nestedTable) return false
        val container = layoutTable || fluidWidth >= CONTAINER_WIDTH
        return when {
            declaredWidth >= CONTAINER_WIDTH -> true
            centered && container -> true
            layoutTable -> inset || coloredPage || nestedTable
            else -> inset && (coloredPage || container)
        }
    }

    /** Fixed widths only; a mail with its own small-screen rules is laid out at the screen width, where they apply. */
    private fun viewportWidth(designed: Boolean): Int? = when {
        responsive || widest > MAX_VIEWPORT -> null
        widest >= CONTAINER_WIDTH -> if (designed) widest else widest + 2 * MailLayout.TEXT_MARGIN
        designed && outerWidth >= MIN_VIEWPORT && outerWidth == widest -> outerWidth
        else -> null
    }

    private fun text(from: Int, to: Int) {
        if (hiddenTag != null) return
        val visible = visibleChars(from, to)
        if (visible == 0) return
        textSeen = true
        if (tables > 0 || containerDiv >= 0) insideText += visible else outsideText += visible
    }

    /** Letters, digits and symbols; white space, entities and the zero-width fillers of preview texts do not count. */
    private fun visibleChars(from: Int, to: Int): Int {
        var count = 0
        var i = from
        while (i < to) {
            val c = html[i]
            if (c == '&') {
                val semicolon = (i until minOf(to, i + MAX_ENTITY)).firstOrNull { html[it] == ';' }
                if (semicolon != null) {
                    i = semicolon + 1
                    continue
                }
            }
            if (!c.isWhitespace() && c !in INVISIBLE) count++
            i++
        }
        return count
    }

    /** One comment, tag or stray `<` at [pos]; always moves [pos] forward. */
    private fun markup() {
        val next = html.getOrNull(pos + 1)
        when {
            html.startsWith("<!--", pos) -> skipPast("-->", pos + COMMENT_OPEN)

            next == '/' -> {
                val name = nameAt(pos + 2)
                pos = tagEnd(pos + 2)
                close(name)
            }

            next != null && next.isLetter() -> {
                val name = nameAt(pos + 1)
                val from = pos + 1 + name.length
                val to = tagEnd(from)
                pos = to
                open(name, html.substring(from, to))
            }

            next == '!' || next == '?' -> pos = tagEnd(pos + 1)

            else -> pos++
        }
    }

    private fun nameAt(from: Int): String {
        var i = from
        while (i < end && i - from < MAX_NAME && html[i].isLetterOrDigit()) i++
        return html.substring(from, i).lowercase()
    }

    /** Just past the `>` that closes the tag, honouring quotes; gives up (and skips what it read) after [MAX_TAG]. */
    private fun tagEnd(from: Int): Int {
        val stop = minOf(end, from + MAX_TAG)
        var quote = NO_QUOTE
        for (i in from until stop) {
            val c = html[i]
            when {
                quote != NO_QUOTE -> if (c == quote) quote = NO_QUOTE
                c == '"' || c == '\'' -> quote = c
                c == '>' -> return i + 1
            }
        }
        return stop
    }

    private fun skipPast(marker: String, from: Int) {
        val at = html.indexOf(marker, from, ignoreCase = true)
        pos = if (at < 0) end else at + marker.length
    }

    private fun open(name: String, attributes: String) {
        if (name == "style") {
            val from = pos
            skipPast("</style", pos)
            styleSheet(html.substring(from, maxOf(from, minOf(pos, end))))
            pos = tagEnd(pos)
            return
        }
        if (name == "title" || name == "script") {
            skipPast("</$name", pos)
            // The `>` of the end tag is not text.
            pos = tagEnd(pos)
            return
        }
        val hidden = hiddenTag
        if (hidden != null) {
            if (name == hidden) hiddenDepth++
            return
        }
        val style = STYLE.find(attributes)?.let { it.groupValues[1] + it.groupValues[2] }.orEmpty()
        if (name !in VOID && (HIDDEN.containsMatchIn(style) || PREHEADER.containsMatchIn(attributes))) {
            hiddenTag = name
            hiddenDepth = 1
            return
        }
        if (name == "img") return image(attributes, style)
        val painted = isColored(attributes, style)
        colored = colored || painted
        if (name in BLOCKS) block(name, attributes, style, painted)
        if (name == "table") tables++
        if (name == "div") divs++
    }

    private fun close(name: String) {
        if (hiddenTag != null) {
            if (name == hiddenTag && --hiddenDepth == 0) hiddenTag = null
            return
        }
        if (name == "table" && tables > 0) tables--
        if (name == "div" && divs > 0) {
            divs--
            if (divs == containerDiv) containerDiv = -1
        }
    }

    private fun image(attributes: String, style: String) {
        // Tracking pixels say their size; a picture without one is as wide as it is.
        val width = pixels(style, attributes) ?: PICTURE_WIDTH
        widestImage = maxOf(widestImage, width)
    }

    private fun block(name: String, attributes: String, style: String, colored: Boolean) {
        val limit = MAX_WIDTH.find(style)
        val limitPx = limit?.groupValues?.get(1)?.toIntOrNull()
        val declared = pixels(style, attributes)
        // `width: 600px; max-width: 100%` gives way on a small screen; so does a table cell, whatever it asks for.
        val fixed = if (declared != null && (limit == null || limitPx != null)) minOf(declared, limitPx ?: declared) else 0
        val hard = maxOf(if (name in CELLS) 0 else fixed, MIN_WIDTH.find(style)?.groupValues?.get(1)?.toIntOrNull() ?: 0)
        widest = maxOf(widest, hard)
        if (textSeen) return

        val padded = hasSidePadding(style) || (CELL_PADDING.find(attributes)?.groupValues?.get(1)?.toIntOrNull() ?: 0) >= MIN_CELL_PADDING
        coloredPage = coloredPage || colored
        inset = inset || padded
        fluidWidth = maxOf(fluidWidth, limitPx ?: 0)
        when (name) {
            "center" -> centered = true

            "table" -> {
                if (tables > 0) nestedTable = true
                if ((BORDER.find(attributes)?.groupValues?.get(1)?.toIntOrNull() ?: 0) > 0) dataTable = true else layoutTable = true
            }
        }
        if (name !in PAGE) {
            declaredWidth = maxOf(declaredWidth, fixed)
            if (outerWidth == 0) outerWidth = hard
        }
        if (name == "div" && containerDiv < 0 && (colored || (limitPx ?: 0) >= CONTAINER_WIDTH || fixed >= CONTAINER_WIDTH)) {
            containerDiv = divs
        }
    }

    private fun styleSheet(css: String) {
        if (SMALL_SCREEN.containsMatchIn(css)) responsive = true
        val backgrounds = BACKGROUND.findAll(css).take(MAX_RULES + 1).toList()
        if (backgrounds.size > MAX_RULES || backgrounds.any { paints(it.groupValues[1]) }) colored = true
        if (!inset && PADDING.findAll(css).take(MAX_RULES).any { sidePadding(it.groupValues[1], it.groupValues[2]) }) inset = true
    }

    private companion object {
        const val MAX_SCAN = 1_000_000
        const val MAX_TAG = 4_000
        const val MAX_NAME = 12
        const val MAX_ENTITY = 12
        const val MAX_RULES = 200
        const val COMMENT_OPEN = 4
        const val NO_QUOTE = '\u0000'

        /** Zero-width characters senders pad the preview text with. */
        const val INVISIBLE = "\u200b\u200c\u200d\u2060\ufeff\u034f\u00ad"

        /** From this width on a container is the frame of a newsletter, not a box inside a letter. */
        const val CONTAINER_WIDTH = 480

        /** Laying out narrower than this would blow a small card up; wider than [MAX_VIEWPORT] is unreadable either way. */
        const val MIN_VIEWPORT = 320
        const val MAX_VIEWPORT = 1_000

        const val PICTURE_WIDTH = 200
        const val MIN_CELL_PADDING = 4

        /** A letter: at least this much text outside the containers, and more than one part in [OUTSIDE_SHARE] of it all. */
        const val OUTSIDE_TEXT = 40
        const val OUTSIDE_SHARE = 4

        val VOID = setOf("img", "br", "hr", "input", "meta", "col", "area", "wbr", "link", "source", "base")
        val PAGE = setOf("html", "body")
        val CELLS = setOf("td", "th", "tr", "tbody", "thead", "tfoot", "html", "body")
        val BLOCKS = CELLS + setOf("table", "div", "center", "section", "article", "main", "header")

        private val IGNORE = RegexOption.IGNORE_CASE
        val STYLE = Regex("""\bstyle\s{0,8}=\s{0,8}(?:"([^"]{0,3000})|'([^']{0,3000}))""", IGNORE)

        /** Not `font-size: 0`: templates put that on the cells around their columns. */
        val HIDDEN =
            Regex(
                """display\s{0,8}:\s{0,8}none|visibility\s{0,8}:\s{0,8}hidden|(?:max-height|opacity)\s{0,8}:\s{0,8}0(?![.\d]{0,4}[1-9])""",
                IGNORE,
            )
        val PREHEADER = Regex("""\bclass\s{0,8}=\s{0,8}["'][^"']{0,200}pre-?header""", IGNORE)
        val WIDTH_ATTRIBUTE = Regex("""\swidth\s{0,8}=\s{0,8}["']?\s{0,8}(\d{1,4})(?:px)?\s{0,8}(?=["'\s>/])""", IGNORE)
        val WIDTH = Regex("""(?:^|[;\s])width\s{0,8}:\s{0,8}(?:(\d{1,4})(?:\.\d{1,6})?px|[\d.]{1,8}%|auto)""", IGNORE)
        val MAX_WIDTH = Regex("""max-width\s{0,8}:\s{0,8}(?:(\d{1,4})(?:\.\d{1,6})?px|[\d.]{1,8}%)""", IGNORE)
        val MIN_WIDTH = Regex("""min-width\s{0,8}:\s{0,8}(\d{1,4})(?:\.\d{1,6})?px""", IGNORE)
        val BORDER = Regex("""\sborder\s{0,8}=\s{0,8}["']?\s{0,8}(\d{1,2})""", IGNORE)
        val CELL_PADDING = Regex("""\scellpadding\s{0,8}=\s{0,8}["']?\s{0,8}(\d{1,3})""", IGNORE)
        val PADDING = Regex("""\bpadding(-left|-right|-inline)?\s{0,8}:\s{0,8}([^;}"']{1,80})""", IGNORE)
        val SMALL_SCREEN = Regex("""@media[^{]{0,200}max-(?:device-)?width""", IGNORE)
        val BACKGROUND_IMAGE = Regex("""\sbackground\s{0,8}=\s{0,8}["']?\s{0,8}[^"'\s>]""", IGNORE)
        val BACKGROUND_ATTRIBUTE = Regex("""\sbgcolor\s{0,8}=\s{0,8}["']?\s{0,8}([^"'\s>]{1,40})""", IGNORE)
        val BACKGROUND = Regex("""background(?:-color|-image)?\s{0,8}:\s{0,8}([^;}]{1,400})""", IGNORE)
        val COLOR = Regex("""#[0-9a-f]{3,8}|(?:rgb|hsl)a?\([^)]{1,60}\)""")
        val WORD = Regex("""[a-z-]{3,24}""")
        val WHITE =
            setOf(
                "#fff",
                "#ffffff",
                "#ffff",
                "#ffffffff",
                "rgb(255,255,255)",
                "rgba(255,255,255,1)",
                "rgba(0,0,0,0)",
                "rgba(255,255,255,0)",
            )

        /** Words of a `background` value that paint nothing. */
        val NEUTRAL =
            setOf(
                "white", "ffffff", "transparent", "none", "inherit", "initial", "unset", "revert", "window",
                "repeat", "no-repeat", "repeat-x", "repeat-y", "scroll", "fixed", "local",
                "top", "left", "right", "bottom", "center", "cover", "contain", "auto", "important",
            )

        fun pixels(style: String, attributes: String): Int? {
            val css = WIDTH.find(style)
            // A style width of any unit wins over the attribute.
            if (css != null) return css.groupValues[1].toIntOrNull()
            return WIDTH_ATTRIBUTE.find(attributes)?.groupValues?.get(1)?.toIntOrNull()
        }

        fun hasSidePadding(style: String): Boolean =
            PADDING.findAll(style).take(MAX_RULES).any { sidePadding(it.groupValues[1], it.groupValues[2]) }

        /** `padding: 20px 0` leaves text at the edge, `padding: 0 20px` does not. */
        fun sidePadding(side: String, value: String): Boolean {
            val parts = value.trim().split(' ', '\t', '\n').filter { it.isNotEmpty() }
            fun set(part: String?) = part != null && part[0] != '0' && part[0].isDigit()
            if (side.isNotEmpty()) return set(parts.firstOrNull())
            return when (parts.size) {
                0 -> false
                1 -> set(parts[0])
                else -> set(parts[1]) || set(parts.getOrNull(LEFT))
            }
        }

        const val LEFT = 3

        fun isColored(attributes: String, style: String): Boolean {
            if (BACKGROUND_IMAGE.containsMatchIn(attributes)) return true
            BACKGROUND_ATTRIBUTE.find(attributes)?.let { if (paints(it.groupValues[1])) return true }
            return BACKGROUND.findAll(style).take(MAX_RULES).any { paints(it.groupValues[1]) }
        }

        private fun paints(value: String): Boolean {
            val css = value.lowercase()
            if ("url(" in css || "gradient(" in css) return true
            val color = COLOR.find(css)
            if (color != null) return color.value.replace(" ", "") !in WHITE
            return WORD.findAll(css).any { it.value !in NEUTRAL }
        }
    }
}
