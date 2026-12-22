package app.damail.android.feature.reader.html

import app.damail.android.core.model.AttachmentMeta
import java.net.URLDecoder

/**
 * Turns a message's HTML into the document handed to the WebView (docs/spec/security.md). Pure
 * string work, no Android types, so it runs on a background dispatcher and is unit tested.
 *
 *  - `cid:` references become absolute URLs on the placeholder host, which only the WebView client
 *    answers (through the authenticated OkHttp client); the real instance never sees a WebView request.
 *  - A Content-Security-Policy `<meta>` is the first thing in the document, so nothing the sender
 *    wrote can precede it. Remote images are only whitelisted after the user asks for them.
 *  - `<meta http-equiv=refresh>`, `<base>` and `<link>` are dropped: they would navigate, re-root URLs or phone home. So
 *    is the sender's viewport: the width to lay out at is decided here.
 *  - The WebView runs from screen edge to screen edge. Mail that brings its own layout gets no margin, written text keeps
 *    16 px ([layoutOf]); the margin belongs to the document, so pictures and backgrounds still bleed.
 */
object HtmlPreparer {
    /** Placeholder host; `BaseUrlInterceptor` swaps in the instance, DNS would never resolve it. */
    const val INLINE_HOST = "damail.invalid"

    class Prepared(
        val document: String,
        /** The mail references http(s) resources (typically tracking pixels), so "load images" is meaningful. */
        val hasRemoteContent: Boolean,
        /** Attachment index → declared content type, for every `cid:` the HTML references. */
        val inlineImages: Map<Int, String>,
    )

    fun inlineUrl(messageId: Long, index: Int): String = "https://$INLINE_HOST${inlinePath(messageId, index)}?inline=1"

    fun inlinePath(messageId: Long, index: Int): String = "/api/v1/messages/$messageId/attachments/$index"

    fun contentSecurityPolicy(allowRemoteImages: Boolean): String {
        val remote = if (allowRemoteImages) " https:" else ""
        return "default-src 'none'; img-src data: cid: https://$INLINE_HOST$remote; style-src 'unsafe-inline'; " +
            "font-src data:; form-action 'none'; base-uri https://$INLINE_HOST"
    }

    /** True when [html] loads something over http(s): `src`, `background`, `srcset` or CSS `url()`. */
    fun hasRemoteContent(html: String): Boolean = REMOTE.containsMatchIn(html)

    /** Whether the mail is a design that fills the page or text that needs a margin, and how wide to lay it out. */
    fun layoutOf(html: String): MailLayout = LayoutScanner(html).scan()

    fun prepare(html: String, messageId: Long, attachments: List<AttachmentMeta>, allowRemoteImages: Boolean): Prepared {
        val layout = layoutOf(html)
        val remote = hasRemoteContent(html)
        val used = mutableMapOf<Int, String>()
        val body = rewriteCids(html, attachments, onUsed = { used[it.index] = it.contentType }) { inlineUrl(messageId, it.index) }
        val cleaned = stripNavigation(body)
        val document =
            buildString(cleaned.length + 1024) {
                append("<!doctype html><html><head><meta charset=\"utf-8\">")
                append("<meta http-equiv=\"Content-Security-Policy\" content=\"")
                append(contentSecurityPolicy(allowRemoteImages))
                append("\">")
                // The document itself has no address (see MailWebView). Relative ones lead to the placeholder host, never
                // anywhere real, and those without a scheme get https. The first base counts; the mail's own are removed.
                append("<base href=\"https://").append(INLINE_HOST).append("/\">")
                append("<meta name=\"viewport\" content=\"width=").append(layout.viewportWidth ?: "device-width").append("\">")
                append("<style>").append(BASE_CSS)
                if (!layout.designed) append(TEXT_CSS)
                if (!layout.colored) append(PAPER_CSS)
                append("</style></head><body>")
                append(cleaned)
                append("</body></html>")
            }
        return Prepared(document, remote, used)
    }

    /**
     * Rewrites `cid:<content-id>` to [urlFor], in a single scan: replacing per attachment would be
     * quadratic for mails with many attachments. Content-IDs compare case-insensitively and may be
     * percent-encoded in the HTML; references without a matching attachment stay as they are.
     */
    fun rewriteCids(
        html: String,
        attachments: List<AttachmentMeta>,
        onUsed: (AttachmentMeta) -> Unit = {},
        urlFor: (AttachmentMeta) -> String,
    ): String {
        val byCid = HashMap<String, AttachmentMeta>()
        for (a in attachments) {
            val key = a.cid?.trim()?.removePrefix("<")?.removeSuffix(">")?.lowercase()
            if (!key.isNullOrEmpty() && key !in byCid) byCid[key] = a
        }
        if (byCid.isEmpty() || !html.contains("cid:", ignoreCase = true)) return html
        // Commas separate srcset candidates and never occur in a Content-ID.
        return CID.replace(html) { m ->
            val id = m.groupValues[1]
            val att = byCid[id.lowercase()] ?: byCid[decode(id).lowercase()]
            if (att == null) {
                m.value
            } else {
                onUsed(att)
                urlFor(att)
            }
        }
    }

    private fun stripNavigation(html: String): String = html
        .replace(DOCTYPE, "")
        .replace(META) { if (META_TO_DROP.containsMatchIn(it.value)) "" else it.value }
        .replace(BASE_TAG, "")
        .replace(LINK_TAG, "")

    private fun decode(s: String): String = runCatching { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)

    // Hostile mail is arbitrary text: every quantifier is bounded (or possessive) so no input makes these regexes quadratic.
    private val REMOTE =
        Regex(
            """(?:src|background|srcset)\s{0,32}=\s{0,32}["']?\s{0,32}(?:https?:)?//|url\(\s{0,32}["']?\s{0,32}(?:https?:)?//""",
            RegexOption.IGNORE_CASE,
        )
    private val CID = Regex("""cid:([^\s"'<>(),]{1,512})""", RegexOption.IGNORE_CASE)
    private val DOCTYPE = Regex("""<!doctype[^>]{0,512}>""", RegexOption.IGNORE_CASE)

    /** Possessive, and looked into only once it is a whole tag: `<meta <meta <meta …` must not be searched over and over. */
    private val META = Regex("""<meta\b[^>]{0,2000}+>""", RegexOption.IGNORE_CASE)

    /** `refresh` navigates; the sender's `viewport` would override ours and cut wide mail off instead of fitting it. */
    private val META_TO_DROP =
        Regex(
            """http-equiv\s{0,8}=\s{0,8}["']?\s{0,8}refresh|name\s{0,8}=\s{0,8}["']?\s{0,8}viewport""",
            RegexOption.IGNORE_CASE,
        )
    private val BASE_TAG = Regex("""<base\b[^>]{0,2000}>""", RegexOption.IGNORE_CASE)

    /** Stylesheets are blocked anyway; `preconnect`/`dns-prefetch` hints would tell the sender the mail was opened. */
    private val LINK_TAG = Regex("""<link\b[^>]{0,2000}>""", RegexOption.IGNORE_CASE)

    /**
     * Reading defaults; the sender's own CSS follows and wins. No `style` on `<body>` so its attributes merge in. No
     * background either: the page color shows through, so mail that paints none has no visible edge (in the dark theme a
     * darkened white would be a grey box on the black page). At least 1 px high: a view of 0 px is one that has not been
     * laid out yet (`BodyHeight`).
     */
    private const val BASE_CSS =
        "html{color:#000;min-height:1px}" +
            "body{margin:0;font:16px/1.5 sans-serif;word-break:break-word;overflow-wrap:anywhere;" +
            "-webkit-text-size-adjust:100%}" +
            "img{max-width:100%;height:auto}a{color:#007aff}pre{white-space:pre-wrap}" +
            "blockquote{margin:0;padding-left:12px;border-left:2px solid #c7c7cc;color:#6c6c70}"

    /** Padding, not margin: senders reset the body margin even in plain letters, and their text must not touch the edge. */
    private const val TEXT_CSS =
        "body{padding:${MailLayout.TEXT_MARGIN_VERTICAL}px ${MailLayout.TEXT_MARGIN}px ${MailLayout.TEXT_MARGIN}px}" +
            // The paragraph margins at both ends would add to that. `:where` weighs nothing, so any rule of the sender wins.
            ":where(body>p:first-child){margin-top:0}:where(body>p:last-child){margin-bottom:0}"

    /**
     * For mail whose only backgrounds are white: let the page be the paper. Nothing changes on the white page; on the
     * black one a darkened white is dark grey, and the mail would sit there as a box.
     */
    private const val PAPER_CSS = "html,body,center,div,p,span,table,tbody,tr,td,th,font{background:transparent!important}"
}
