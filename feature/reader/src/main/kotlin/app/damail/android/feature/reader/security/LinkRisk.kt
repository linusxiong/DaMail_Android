package app.damail.android.feature.reader.security

import app.damail.android.core.model.MessageSecurity
import app.damail.android.core.model.Risk
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Why the app asks before opening a link, and what to show in the confirmation (port of web `lib/securityLink.ts`). */
@Serializable
data class LinkWarning(
    /** The address the link points to, as the server recorded it (or as parsed when it did not list the link). */
    val href: String,
    /** Final destination when the link is a tracking redirect to somewhere else. */
    val target: String?,
    val host: String,
    val mainDomain: String,
    /** Server link flags: hosted, lookalike, ip, userinfo, punycode, mismatch, shortener. */
    val flags: List<String>,
    /** The host the visible link text claims, for the `mismatch` explanation. */
    val shownHost: String?,
    /** The whole mail was judged dangerous, so every web link needs confirmation. */
    val dangerousMail: Boolean,
)

/** One URL split for display: the registrable domain is emphasized. */
data class UrlParts(val before: String, val sub: String, val main: String, val after: String)

object LinkRisk {
    /**
     * Returns a warning when opening [rawHref] needs confirmation: the mail is dangerous, or the server flagged this
     * link in `security.links`. Null (open directly) for safe links and for anything that is not http(s).
     * Matching uses the server's normalized `href`, so differences like a missing trailing slash do not matter.
     */
    fun check(rawHref: String, security: MessageSecurity?): LinkWarning? {
        val url = parseHttp(rawHref) ?: return null
        val href = url.toString().take(MAX_HREF)
        val matched = security?.links?.firstOrNull { sameLink(it.href, href) }
        val flags = matched?.flags.orEmpty()
        val dangerousMail = security?.verdict == Risk.Dangerous
        if (!dangerousMail && flags.isEmpty()) return null
        val host = (matched?.host?.takeIf { it.isNotBlank() } ?: url.host).lowercase().removeSurrounding("[", "]")
        val shown = matched?.text?.let { SHOWN_URL.find(it.replace(WHITESPACE, " ").trim())?.groupValues?.get(1)?.lowercase() }
        return LinkWarning(
            href = url.toString(),
            target = matched?.target?.takeIf { it.isNotBlank() },
            host = host,
            mainDomain = baseDomain(host),
            flags = flags,
            shownHost = shown,
            dangerousMail = dangerousMail,
        )
    }

    /** Parses an `http(s)` link; protocol-relative links count as https (as the server does). */
    fun parseHttp(raw: String): HttpUrl? {
        val trimmed = raw.trim()
        val normalized = if (trimmed.startsWith("//")) "https:$trimmed" else trimmed
        val url = normalized.toHttpUrlOrNull() ?: return null
        return url.takeIf { it.scheme == "http" || it.scheme == "https" }
    }

    private fun sameLink(recorded: String, href: String): Boolean = recorded == href || recorded.trimEnd('/') == href.trimEnd('/')

    /** Registrable domain, aware of the common two-level public suffixes the server also knows. */
    fun baseDomain(host: String): String {
        val h = host.lowercase().trimEnd('.').removeSurrounding("[", "]")
        if (isIpHost(h)) return h
        val parts = h.split('.')
        if (parts.size <= 2) return h
        val last2 = parts.takeLast(2).joinToString(".")
        return if (last2 in SECOND_LEVEL) parts.takeLast(3).joinToString(".") else last2
    }

    /** Splits [href] into `before` + subdomain + registrable domain + `after` so the domain can be highlighted. */
    fun split(href: String): UrlParts {
        val whole = UrlParts("", "", href, "")
        val url = href.toHttpUrlOrNull() ?: return whole
        val host = url.host
        val main = baseDomain(host)
        val schemeEnd = href.indexOf("//")
        if (schemeEnd < 0) return whole
        val authStart = schemeEnd + 2
        val authEnd = href.indexOfAny(charArrayOf('/', '?', '#'), authStart).let { if (it < 0) href.length else it }
        val at = href.substring(authStart, authEnd).lastIndexOf('@')
        val hostStart = href.indexOf(host, if (at >= 0) authStart + at + 1 else authStart, ignoreCase = true)
        if (hostStart < 0 || hostStart >= authEnd) return whole
        val before = href.substring(0, hostStart)
        val after = href.substring(hostStart + host.length)
        val clean = host.removeSurrounding("[", "]")
        return if (clean.lowercase().endsWith(main) && clean.length > main.length) {
            val cut = clean.length - main.length
            UrlParts(before, clean.substring(0, cut), clean.substring(cut), after)
        } else {
            UrlParts(before, "", host, after)
        }
    }

    private fun isIpHost(host: String): Boolean = IPV4.matches(host) || host.contains(':')

    private val IPV4 = Regex("""\d{1,3}(?:\.\d{1,3}){3}""")
    private val WHITESPACE = Regex("""\s+""")
    private val SHOWN_URL = Regex("""^(?:https?://)?((?:[a-z0-9-]+\.)+[a-z]{2,})(?:[/:?#]\S*)?$""", RegexOption.IGNORE_CASE)
    private const val MAX_HREF = 1000
    private val SECOND_LEVEL =
        (
            "co.uk org.uk ac.uk gov.uk me.uk com.au net.au org.au edu.au gov.au com.cn net.cn org.cn gov.cn edu.cn " +
                "com.hk com.tw com.sg com.my com.ph com.vn com.br com.mx com.ar com.co com.tr com.sa com.eg com.pk " +
                "co.jp ne.jp or.jp ac.jp co.kr or.kr co.nz co.in co.za co.id co.il co.th amazonaws.com.cn"
            ).split(' ').toSet()
}
