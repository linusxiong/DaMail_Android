package app.damail.android.feature.compose

/**
 * Whether a mail says that something is attached. Asks for a phrase with which the writer hands over a file, not for the
 * word alone: "I saw your attachment" or "no attachment" must not hold up a mail. A phrase it does not know is sent
 * without a question, which is no worse than before.
 */
internal object AttachmentMention {
    /** Start of a clause, in either script. */
    private const val START = """(?:^|[\n.,;:!?。，；：！？、]) ?"""

    /** End of a clause; a question mark asks the reader about their file. */
    private const val END = """(?=$|[\n.,;:!。，；：！、 ])"""

    private val zh = listOf(
        // 请见附件，详见附件; not 看见附件, 没见附件
        """(?<![看没未不])见附件""",
        """(?<!不用|无需|没有)(?:请|麻烦)(?:您|你)?(?:先|再|帮忙)?(?:查收|查阅|查看|审阅|参阅|参考|参见|看|看看|看下|看一下|下载|打开)附件""",
        """(?<![没未不])查收附件""",
        """附件请(?:查收|查阅|查看|审阅|参阅|参考|过目|下载)""",
        """(?:随信|随函|随邮件|随附|现|已|特|我|$START)附上(?!.{0,8}(?:链接|地址|网址|代码|电话|微信|账号|密码))""",
        """${START}附件(?:是|为)(?!不|否|空|坏|损|打不开)""",
        """(?<![不没])在附件(?:里|中|内)$END""",
    )

    private val en = listOf(
        """\b(?:is|are) attached\b(?! to\b(?! this (?:e-?mail|message|mail)\b))""",
        """(?<!\bnot |n't |\bcannot |\byou |\bi )\b(?:see|find) (?:the |my |our )?attached\b""",
        """\bplease (?:see|find|review|check|open|refer to) (?:the |my |our )?attachments?\b""",
        """\b(?:i|we)(?:'ve| have|'m| am|'re| are)? (?:also |just )?(?:attached|attaching|enclosed|enclosing)\b(?! to\b)""",
        """${START}attached (?:is|are|please|you)\b""",
    )

    private val phrases = (zh + en).map { Regex(it, RegexOption.IGNORE_CASE) }

    /** [body] is the writer's own text: signature and quoted mail are kept apart, quoted lines pasted in are left out. */
    fun isIn(body: String): Boolean {
        val text = body.lineSequence()
            .map { it.replace(SPACES, " ").trim() }
            .filterNot { it.startsWith(">") }
            .joinToString("\n")
            .replace('’', '\'')
        return phrases.any { it.containsMatchIn(text) }
    }

    private val SPACES = Regex("""[\s\u00a0\u3000]+""")
}
