package app.damail.android.core.ui.navigation

import app.damail.android.core.model.ComposeMode
import java.io.ByteArrayOutputStream

/**
 * RFC 6068 `mailto:` links as compose routes. Links come from other apps and web pages, so everything is
 * untrusted: only `to`, `cc`, `bcc`, `subject` and `body` are read (other header fields, such as `from` or
 * `in-reply-to`, are ignored), control characters are removed, and every value has a hard length cap. Strict
 * address validation is the composer's job (it needs the same rules as the server); here only obviously
 * broken tokens are dropped.
 */
object MailtoLink {
    /** Fields that arrive next to the link as intent extras (`EXTRA_EMAIL`, `EXTRA_CC`, ...); the link wins. */
    class Extras(
        val to: List<String> = emptyList(),
        val cc: List<String> = emptyList(),
        val bcc: List<String> = emptyList(),
        val subject: String? = null,
        val text: String? = null,
    )

    /** The compose route for [uri], or null when it is not a `mailto:` link. A bare `mailto:` opens an empty composer. */
    fun parse(uri: String, extras: Extras = Extras()): Route.Compose? {
        if (!uri.regionMatches(0, SCHEME, 0, SCHEME.length, ignoreCase = true)) return null
        val rest = uri.take(MAX_URI).substring(SCHEME.length).substringBefore('#')
        val path = rest.substringBefore('?')
        val query = if ('?' in rest) rest.substringAfter('?') else ""

        val to = mutableListOf<String>()
        val cc = mutableListOf<String>()
        val bcc = mutableListOf<String>()
        var subject: String? = null
        var body: String? = null
        addresses(decode(path), to)
        for (pair in query.split('&')) {
            if (pair.isEmpty()) continue
            val name = decode(pair.substringBefore('=')).trim().lowercase()
            val value = if ('=' in pair) decode(pair.substringAfter('=')) else ""
            when (name) {
                "to" -> addresses(value, to)
                "cc" -> addresses(value, cc)
                "bcc" -> addresses(value, bcc)
                "subject" -> if (subject == null) subject = value
                "body" -> if (body == null) body = value
            }
        }
        extras.to.forEach { addresses(it, to) }
        extras.cc.forEach { addresses(it, cc) }
        extras.bcc.forEach { addresses(it, bcc) }
        if (subject == null) subject = extras.subject
        if (body == null) body = extras.text

        return Route.Compose(
            mode = ComposeMode.New,
            to = joined(to),
            cc = joined(cc),
            bcc = joined(bcc),
            subject = cleanSubject(subject),
            body = cleanBody(body),
        )
    }

    /** Percent-decoding as RFC 3986 defines it: `+` stays a plus (unlike form encoding); bad escapes stay as typed. */
    internal fun decode(text: String): String {
        if ('%' !in text) return text
        val out = StringBuilder(text.length)
        val bytes = ByteArrayOutputStream()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            val hi = if (c == '%' && i + 2 < text.length) hex(text[i + 1]) else -1
            val lo = if (hi >= 0) hex(text[i + 2]) else -1
            if (hi >= 0 && lo >= 0) {
                bytes.write(hi * 16 + lo)
                i += 3
            } else {
                flush(bytes, out)
                out.append(c)
                i++
            }
        }
        flush(bytes, out)
        return out.toString()
    }

    private fun flush(bytes: ByteArrayOutputStream, out: StringBuilder) {
        if (bytes.size() == 0) return
        out.append(String(bytes.toByteArray(), Charsets.UTF_8))
        bytes.reset()
    }

    private fun hex(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }

    /**
     * Keeps one address list as typed (it may hold `"Name, Last" <a@b>`; the composer tokenizes it with the
     * server's rules). Only a list that cannot be an address at all is dropped: no `@`, too long, control characters.
     */
    private fun addresses(text: String, into: MutableList<String>) {
        val clean = text.trim()
        if (into.size < MAX_RECIPIENTS && clean.length <= MAX_ADDRESS_FIELD && '@' in clean && clean.none { it.isISOControl() }) {
            into += clean
        }
    }

    private fun joined(list: List<String>): String? = list.distinct().joinToString(", ").takeIf { it.isNotBlank() }

    /** One line: a header cannot hold line breaks (header injection), and the server caps subjects at 998 characters. */
    private fun cleanSubject(text: String?): String? = text
        ?.map { if (it.isISOControl()) ' ' else it }
        ?.joinToString("")
        ?.trim()
        ?.take(MAX_SUBJECT)
        ?.takeIf { it.isNotEmpty() }

    /** Plain text with `\n` line breaks (links use CRLF); other control characters are dropped. */
    private fun cleanBody(text: String?): String? = text
        ?.replace("\r\n", "\n")
        ?.replace('\r', '\n')
        ?.filter { it == '\n' || it == '\t' || !it.isISOControl() }
        ?.take(MAX_BODY)
        ?.takeIf { it.isNotBlank() }

    private const val SCHEME = "mailto:"
    private const val MAX_URI = 60_000
    private const val MAX_RECIPIENTS = 20
    private const val MAX_ADDRESS_FIELD = 4_000
    private const val MAX_SUBJECT = 998
    private const val MAX_BODY = 20_000
}
