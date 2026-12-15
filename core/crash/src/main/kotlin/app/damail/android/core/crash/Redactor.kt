package app.damail.android.core.crash

/**
 * Removes what must not leave the device from crash text: the user's server address, addresses and
 * IPs, cookies, tokens and passwords. Over-redacting is fine (a lost word costs nothing); leaking a
 * host or a session does. Every rule is idempotent, so a report can be redacted again before upload.
 *
 * Patterns find URLs, e-mail addresses, IPs, bare host names, `key=value` secrets, `Bearer ...`,
 * JWTs and long opaque tokens. [known] adds literal values the app is sure about (the configured
 * server's host): they are removed even where no pattern would recognise them.
 *
 * Stack frames only hold class and method names, so [code] skips the host and long-token rules that
 * would eat package names such as `app.damail.android`.
 */
class Redactor(private val known: () -> Collection<String> = { emptyList() }) {
    /** Redacts free text: exception messages, trace dumps, descriptions. */
    fun text(input: String?): String? = input?.let { redactText(it.take(MAX_INPUT)) }

    /** Redacts a code identifier (class, method, file name). */
    fun code(input: String?): String? = input?.let { redactCode(it.take(MAX_INPUT)) }

    // Stack frames in a trace dump are code: `Foo.run(Foo.java:1)` must not look like a host named "Foo.run".
    private fun redactText(input: String): String = input.lines().joinToString("\n") { line ->
        if (frameLine.containsMatchIn(line)) redactCode(line) else redactProse(line)
    }

    private fun redactProse(input: String): String {
        var s = redactCode(input)
        s = jsonInput.replace(s) { it.groupValues[1] + OMITTED }
        s = ipv6Full.replace(s, IP)
        s = ipv6Short.replace(s, IP)
        for (literal in known()) {
            if (literal.length < MIN_LITERAL) continue
            s = Regex("(?<![A-Za-z0-9])" + Regex.escape(literal) + "(?![A-Za-z0-9])", RegexOption.IGNORE_CASE).replace(s, HOST)
        }
        s = host.replace(s, HOST)
        return longToken.replace(s, TOKEN)
    }

    private fun redactCode(input: String): String {
        var s = cookieLine.replace(input) { it.groupValues[1] + ": " + TOKEN }
        s = authHeader.replace(s) { it.groupValues[1] + ": " + TOKEN }
        s = scheme.replace(s) { it.groupValues[1] + " " + TOKEN }
        s = jwt.replace(s, TOKEN)
        s = secretPair.replace(s) { it.groupValues[1] + it.groupValues[2] + TOKEN }
        s = url.replace(s) { m ->
            val trimmed = m.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}')
            URL + m.value.substring(trimmed.length)
        }
        s = email.replace(s, EMAIL)
        return ipv4.replace(s, IP)
    }

    companion object {
        const val URL = "<url>"
        const val EMAIL = "<email>"
        const val IP = "<ip>"
        const val HOST = "<host>"
        const val TOKEN = "<token>"
        private const val OMITTED = "<omitted>"
        private const val MAX_INPUT = 200_000
        private const val MIN_LITERAL = 3

        /** The process-wide instance: also removes [KnownValues]. */
        val Default = Redactor { KnownValues.values }

        // Header lines: the whole value goes, however many cookies it holds.
        private val cookieLine = Regex("""(?i)\b((?:set-)?cookie2?)\s*:[^\r\n]*""")
        private val authHeader = Regex("""(?i)\b((?:proxy-)?authorization)\s*[:=][^\r\n]*""")
        private val scheme = Regex("""(?i)\b(bearer|basic|digest)\s+[A-Za-z0-9._~+/=\-]{6,}""")
        private val jwt = Regex("""\beyJ[A-Za-z0-9_\-]{4,}\.[A-Za-z0-9_\-]{4,}(?:\.[A-Za-z0-9_\-]*)?""")

        // key=value, key: value and "key":"value" for names that carry credentials.
        private val secretPair = Regex(
            """(?i)\b(dm_session|cf_authorization|cf_binding|cf_clearance|__cf_bm|jsessionid|session_?id|session""" +
                """|(?:csrf|xsrf|access|refresh|id|auth|api|bearer)[_-]?token|token|api[_-]?key|x-api-key""" +
                """|client[_-]?secret|secret|password|passwd|pwd|cf-access-client-id|cf-access-client-secret)""" +
                """(["']?\s*[=:]\s*["']?)[^\s;,&"'<>)\]}]+""",
        )

        private val url = Regex("""\b[A-Za-z][A-Za-z0-9+.\-]{1,15}://[^\s<>"'`]+""")
        private val email = Regex("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9\-]+(?:\.[A-Za-z0-9\-]+)+""")
        private val ipv4 = Regex("""(?<![\w.])(?:\d{1,3}\.){3}\d{1,3}(?::\d{1,5})?(?!\w|\.\d)""")

        // Needs at least five colons, or "::": plain times like 12:30:45 stay.
        private val ipv6Full = Regex("""(?i)(?<![\w:.])(?:[0-9a-f]{1,4}:){5,7}[0-9a-f]{1,4}(?![\w:])""")
        private val ipv6Short = Regex(
            """(?i)(?<![\w:.])(?:[0-9a-f]{1,4}(?::[0-9a-f]{1,4}){0,6})?::(?:[0-9a-f]{1,4}(?::[0-9a-f]{1,4}){0,6})?(?![\w:])""",
        )

        /** The text after kotlinx.serialization's "JSON input:" is a slice of the response body (mail content). */
        private val frameLine = Regex("""^\s*(?:at |native: #\d+ |#\d+ pc )""")
        private val jsonInput = Regex("""(?i)(JSON input:\s*)[^\r\n]*""")

        // Host names ending in a known top-level domain. The lookahead keeps `java.net.UnknownHostException`
        // (the "TLD" is followed by more words) from matching; the list is short on purpose: `libc.so`,
        // `build.gradle.kts` and `readme.md` are not hosts.
        private val tlds = (
            "com net org edu gov mil int info biz io dev app me co cc tv xyz top site online cloud tech email mail link club shop " +
                "store ai ws in is to us uk de fr ru cn jp kr hk tw sg au ca nl se no fi ch es br eu asia pro one pw vip fun " +
                "live icu work world host page space local lan internal home test example invalid localhost intranet corp"
            ).split(' ').joinToString("|")
        private val label = """[a-z0-9_](?:[a-z0-9_\-]{0,61}[a-z0-9_])?"""
        private val host = Regex("""(?i)(?<![\w.\-@])(?:$label\.)+(?:$tlds)(?::\d{1,5})?(?![\w\-]|\.\w)""")

        // 32+ characters of letters and digits (at least one of each): session ids, hashes, API keys.
        private val longToken = Regex("""\b(?=[A-Za-z_\-]*\d)(?=[0-9_\-]*[A-Za-z])[A-Za-z0-9_\-]{32,}=*""")
    }
}
