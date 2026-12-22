package app.damail.android.feature.mail.search

/**
 * DaMail search syntax with the Chinese spellings, ported from web/src/lib/search.ts so that a
 * query typed in either language reaches the server as the same English syntax:
 *   分类:账单 → category:finance   优先级:高 → priority:high   需回复 → is:needs-reply
 *   发件人:张三 → from:张三   今天 → after:today   近7天 → after:7d   之后:3个月 → after:3m
 * Quoted phrases and plain keywords stay as typed. [localizeQuery] writes the Chinese spelling back
 * for display. Pure Kotlin, no Android dependencies.
 */
enum class SearchLang { Zh, En }

/** Category display names in Chinese (alias → canonical key). */
private val CATEGORY_ALIAS =
    mapOf(
        "重要" to "important",
        "工作" to "work",
        "个人" to "personal",
        "账单" to "finance",
        "财务" to "finance",
        "账单财务" to "finance",
        "验证码" to "verification",
        "物流" to "shipping",
        "快递" to "shipping",
        "通知" to "notification",
        "系统通知" to "notification",
        "社交" to "social",
        "营销" to "marketing",
        "推广" to "marketing",
        "广告" to "marketing",
        "营销推广" to "marketing",
        "垃圾" to "spam",
    )

val CATEGORY_ZH =
    mapOf(
        "important" to "重要",
        "work" to "工作",
        "personal" to "个人",
        "finance" to "账单",
        "verification" to "验证码",
        "shipping" to "物流",
        "notification" to "通知",
        "social" to "社交",
        "marketing" to "营销",
        "spam" to "垃圾",
    )

private val PRIORITY_ALIAS = mapOf("高" to "high", "普通" to "normal", "中" to "normal", "低" to "low")
val PRIORITY_ZH = mapOf("high" to "高", "normal" to "普通", "low" to "低")

private val FOLDER_ALIAS =
    mapOf(
        "收件箱" to "inbox",
        "已发送" to "sent",
        "草稿" to "drafts",
        "草稿箱" to "drafts",
        "已删除" to "trash",
        "废纸篓" to "trash",
        "垃圾邮件" to "junk",
        "归档" to "archive",
    )
val FOLDER_ZH =
    mapOf(
        "inbox" to "收件箱",
        "sent" to "已发送",
        "drafts" to "草稿箱",
        "trash" to "已删除",
        "junk" to "垃圾邮件",
        "archive" to "归档",
    )

/** Prefixes that take a value (Chinese → English). */
private val KEY_ALIAS =
    mapOf(
        "分类" to "category",
        "类别" to "category",
        "优先级" to "priority",
        "发件人" to "from",
        "来自" to "from",
        "收件人" to "to",
        "发给" to "to",
        "主题" to "subject",
        "账户" to "account",
        "邮箱" to "account",
        "文件夹" to "folder",
        "标签" to "label",
        "之后" to "after",
        "之前" to "before",
    )

/** Prefixes the server understands and how a Chinese UI spells them. `is` and `has` are written as status words. */
val KEY_ZH =
    linkedMapOf(
        "from" to "发件人",
        "to" to "收件人",
        "subject" to "主题",
        "account" to "邮箱",
        "folder" to "文件夹",
        "label" to "标签",
        "after" to "之后",
        "before" to "之前",
        "category" to "分类",
        "priority" to "优先级",
    )
private val ANY_KEYS: Set<String> = KEY_ZH.keys + setOf("is", "has")

/** Standalone status words (Chinese → English). */
private val FLAG_ALIAS =
    mapOf(
        "需回复" to "is:needs-reply",
        "待回复" to "is:needs-reply",
        "需要回复" to "is:needs-reply",
        "有验证码" to "has:code",
        "有附件" to "has:attachment",
        "未读" to "is:unread",
        "已读" to "is:read",
        "星标" to "is:starred",
        "旗标" to "is:starred",
        "已回复" to "is:answered",
        "今天" to "after:today",
        "近7天" to "after:7d",
        "近30天" to "after:30d",
        "有风险" to "is:risky",
        "风险邮件" to "is:risky",
        "危险邮件" to "is:dangerous",
        "可疑邮件" to "is:suspicious",
    )

val FLAG_ZH =
    mapOf(
        "is:unread" to "未读",
        "is:read" to "已读",
        "is:starred" to "旗标",
        "is:answered" to "已回复",
        "is:needs-reply" to "需回复",
        "has:attachment" to "有附件",
        "has:code" to "有验证码",
        "after:today" to "今天",
        "after:7d" to "近7天",
        "after:30d" to "近30天",
        "is:risky" to "有风险",
        "is:dangerous" to "危险邮件",
        "is:suspicious" to "可疑邮件",
    )

private val DATE_UNIT_ZH = mapOf("d" to "天", "w" to "周", "m" to "个月", "y" to "年")

private val DATE_ZH_PATTERN = Regex("^(\\d{1,4})(天|周|个?月|年)$")
private val DATE_EN_PATTERN = Regex("^(\\d{1,4})([dwmy])$")

private fun dateToEn(value: String): String {
    if (value == "今天") return "today"
    if (value == "昨天") return "yesterday"
    val m = DATE_ZH_PATTERN.find(value) ?: return value
    val unitText = m.groupValues[2]
    val unit =
        when {
            unitText.endsWith("月") -> "m"
            unitText == "天" -> "d"
            unitText == "周" -> "w"
            else -> "y"
        }
    return "${m.groupValues[1]}$unit"
}

private fun dateToZh(value: String): String {
    val v = value.lowercase()
    if (v == "today") return "今天"
    if (v == "yesterday") return "昨天"
    val m = DATE_EN_PATTERN.find(v) ?: return value
    return "${m.groupValues[1]}${DATE_UNIT_ZH.getValue(m.groupValues[2])}"
}

/** One word: optional `-`, optional `key:`, value possibly quoted ("a b"). */
private val TOKEN = Regex("(-?)((?:[^\\s\"：:]+[:：])?\"[^\"]*\"?|\\S+)")
private val KEY_VALUE = Regex("^([^:：]+)[:：](.*)$")
private val KEY_VALUE_NONEMPTY = Regex("^([^:：]+)[:：](.+)$")
private val ASCII_KEY_VALUE = Regex("^(\\w+):(.+)$")

data class QueryToken(
    /** Original text including the leading `-`. */
    val text: String,
    val start: Int,
    val end: Int,
    val neg: Boolean,
    /** Text before the colon as typed; null without a colon. */
    val rawKey: String?,
    /** English prefix (`from`, `is`, …); null when unknown. */
    val key: String?,
    /** Text after the colon without quotes. */
    val value: String,
)

private fun unquote(v: String) = v.removePrefix("\"").removeSuffix("\"")

/** Adds quotes when the value contains whitespace. */
fun quoteValue(v: String) = if (v.any { it.isWhitespace() }) "\"$v\"" else v

fun canonicalKey(raw: String): String? {
    val lower = raw.lowercase()
    if (lower in ANY_KEYS) return lower
    return KEY_ALIAS[raw]
}

private fun splitToken(neg: String, body: String, start: Int): QueryToken {
    val m = if (body.startsWith("\"")) null else KEY_VALUE.find(body)
    return QueryToken(
        text = neg + body,
        start = start,
        end = start + neg.length + body.length,
        neg = neg == "-",
        rawKey = m?.groupValues?.get(1),
        key = m?.let { canonicalKey(it.groupValues[1]) },
        value = unquote(m?.groupValues?.get(2) ?: body),
    )
}

fun tokenize(input: String): List<QueryToken> = TOKEN.findAll(input).map {
    splitToken(it.groupValues[1], it.groupValues[2], it.range.first)
}.toList()

private fun convert(token: String): String {
    if (token.startsWith("\"")) return token
    FLAG_ALIAS[token]?.let { return it }
    val m = KEY_VALUE_NONEMPTY.find(token) ?: return token
    // Chinese prefixes become English; English prefixes may also take Chinese values (category:账单).
    val lower = m.groupValues[1].lowercase()
    val key = KEY_ALIAS[m.groupValues[1]] ?: lower.takeIf { it in KEY_ZH } ?: return token
    val value = m.groupValues[2]
    return when (key) {
        "category" -> "category:${CATEGORY_ALIAS[value] ?: value}"
        "priority" -> "priority:${PRIORITY_ALIAS[value] ?: value}"
        "folder" -> "folder:${FOLDER_ALIAS[value] ?: value}"
        "after", "before" -> "$key:${dateToEn(value)}"
        else -> "$key:$value"
    }
}

/** Before sending: Chinese spellings become English syntax and extra spaces collapse. */
fun normalizeQuery(input: String): String = tokenize(input.trim()).joinToString(" ") { tk ->
    (if (tk.neg) "-" else "") + convert(tk.text.removePrefix(if (tk.neg) "-" else ""))
}

private fun tokenToZh(body: String): String {
    if (body.startsWith("\"")) return body
    FLAG_ZH[body.lowercase()]?.let { return it }
    val m = ASCII_KEY_VALUE.find(body) ?: return body
    val key = m.groupValues[1].lowercase()
    if (key !in KEY_ZH) return body
    val raw = m.groupValues[2]
    val value =
        when (key) {
            "category" -> CATEGORY_ZH[raw.lowercase()] ?: raw
            "priority" -> PRIORITY_ZH[raw.lowercase()] ?: raw
            "folder" -> FOLDER_ZH[raw.lowercase()] ?: raw
            "after", "before" -> dateToZh(raw)
            else -> raw
        }
    return "${KEY_ZH.getValue(key)}:$value"
}

/** Display form: English syntax in the UI language (`from:amazon` → `发件人:amazon` in Chinese). */
fun localizeQuery(q: String, lang: SearchLang): String {
    if (lang == SearchLang.En || q.isEmpty()) return q
    return tokenize(q).joinToString(" ") { tk -> (if (tk.neg) "-" else "") + tokenToZh(tk.text.removePrefix(if (tk.neg) "-" else "")) }
}

/** Drops the [index]-th word (the × on a condition chip). */
fun removeToken(q: String, index: Int): String = tokenize(q).filterIndexed { i, _ -> i != index }.joinToString(" ") { it.text }

/** True when the (normalized) query already contains [token]. */
fun hasToken(q: String, token: String): Boolean {
    val target = token.lowercase()
    return tokenize(normalizeQuery(q)).any { it.text.lowercase() == target }
}

/** Adds or removes a condition (quick filters). Returns English syntax. */
fun toggleToken(q: String, token: String): String {
    val norm = normalizeQuery(q)
    val target = token.lowercase()
    val i = tokenize(norm).indexOfFirst { it.text.lowercase() == target }
    if (i >= 0) return removeToken(norm, i)
    return if (norm.isNotEmpty()) "$norm $token" else token
}

// ---- word under the cursor: decides what to suggest ----

data class CursorWord(
    val start: Int,
    val end: Int,
    /** The whole word including `-`; empty on whitespace. */
    val text: String,
    val neg: Boolean,
    val rawKey: String?,
    val key: String?,
    /** Typed value between the colon and the cursor. */
    val value: String,
    /** Inside an unclosed quote: no suggestions. */
    val inQuote: Boolean,
)

private val WORD_KEY_VALUE = Regex("^([^:：\"]+)[:：](.*)$")
private val TYPED_VALUE = Regex("^[^:：\"]+[:：](.*)$")

fun wordAt(input: String, cursor: Int): CursorWord {
    val at = cursor.coerceIn(0, input.length)
    var start = at
    while (start > 0 && !input[start - 1].isWhitespace()) start--
    var end = at
    while (end < input.length && !input[end].isWhitespace()) end++
    val inQuote = input.substring(0, at).count { it == '"' } % 2 == 1
    val text = input.substring(start, end)
    val neg = text.startsWith("-")
    val body = text.substring(if (neg) 1 else 0)
    val typed = input.substring(minOf(start + (if (neg) 1 else 0), at), at)
    val m = WORD_KEY_VALUE.find(body)
    val tm = TYPED_VALUE.find(typed)
    return CursorWord(
        start = start,
        end = end,
        text = text,
        neg = neg,
        rawKey = m?.groupValues?.get(1),
        key = m?.let { canonicalKey(it.groupValues[1]) },
        value = tm?.let { unquote(it.groupValues[1]) } ?: "",
        inQuote = inQuote,
    )
}

data class Replacement(val value: String, val cursor: Int)

/**
 * Replaces the word at the cursor with [insert]. An insert ending with a colon (only the prefix)
 * gets no trailing space so the value can follow; anything else gets one.
 */
fun replaceWord(input: String, start: Int, end: Int, insert: String): Replacement {
    val head = input.substring(0, start)
    val tail = input.substring(end)
    val open = insert.endsWith(":") || insert.endsWith("：") || insert == "-" || insert.isEmpty()
    val gap = if (open) {
        ""
    } else if (tail.startsWith(" ")) {
        ""
    } else {
        " "
    }
    val pre = if (head.isNotEmpty() && !head.last().isWhitespace()) "$head " else head
    return Replacement(pre + insert + gap + tail, pre.length + insert.length + if (open) 0 else 1)
}

// ---- suggestions for condition names ----

data class KeyOption(
    /** Text to insert (ends with a colon for a prefix, otherwise a complete condition). */
    val insert: String,
    /** The English prefix or condition it stands for. */
    val canonical: String,
)

private val KEY_ORDER = listOf("from", "to", "subject", "account", "folder", "label", "category", "priority", "after", "before")
private val FLAG_ORDER =
    listOf(
        "is:unread",
        "is:starred",
        "has:attachment",
        "is:needs-reply",
        "has:code",
        "is:answered",
        "is:read",
        "after:today",
        "after:7d",
        "after:30d",
        "is:risky",
        "is:dangerous",
        "is:suspicious",
    )
private val FLAG_EN_WORDS =
    mapOf(
        "after:today" to listOf("today"),
        "after:7d" to listOf("week", "7d"),
        "after:30d" to listOf("month", "30d"),
        "is:needs-reply" to listOf("reply", "needs-reply"),
        "has:code" to listOf("code"),
        "is:risky" to listOf("risk", "risky", "phishing"),
        "is:dangerous" to listOf("danger", "dangerous"),
        "is:suspicious" to listOf("suspicious"),
    )

/** Contains non-ASCII characters (Chinese): suggestions then use the Chinese spelling. */
fun isZhText(s: String) = s.any { it.code > 0x7f }

private fun score(w: String, names: List<String>): Int {
    var best = 0
    for (name in names.map { it.lowercase() }) {
        when {
            name == w -> best = maxOf(best, 3)
            name.startsWith(w) -> best = maxOf(best, 2)
            w.length >= 2 && name.contains(w) -> best = maxOf(best, 1)
        }
    }
    return best
}

fun keyOptions(typed: String, limit: Int = 6): List<KeyOption> {
    val w = typed.lowercase()
    if (w.isEmpty()) return emptyList()
    val zh = isZhText(typed)
    class Scored(val option: KeyOption, val score: Int, val order: Int)
    val out = ArrayList<Scored>()
    KEY_ORDER.forEachIndexed { i, k ->
        val zhKeys = KEY_ALIAS.filterValues { it == k }.keys
        val s = score(w, listOf(k) + zhKeys)
        if (s > 0) out += Scored(KeyOption(if (zh) "${KEY_ZH.getValue(k)}:" else "$k:", "$k:"), s, i)
    }
    FLAG_ORDER.forEachIndexed { i, f ->
        val zhFlags = FLAG_ALIAS.filterValues { it == f }.keys
        val words = listOf(f, f.substringAfter(':')) + (FLAG_EN_WORDS[f] ?: emptyList()) + zhFlags
        val s = score(w, words)
        if (s > 0) out += Scored(KeyOption(if (zh) FLAG_ZH.getValue(f) else f, f), s, i + KEY_ORDER.size)
    }
    return out
        .filter { it.option.insert.lowercase() != w }
        .sortedWith(compareByDescending<Scored> { it.score }.thenBy { it.order })
        .take(limit)
        .map { it.option }
}

/** Spelling of a value for insertion: Chinese prefixes take Chinese values, English prefixes English ones. */
fun valueSpelling(key: String, canonicalValue: String, lang: SearchLang): String {
    if (lang == SearchLang.En) return quoteValue(canonicalValue)
    return when (key) {
        "category" -> CATEGORY_ZH[canonicalValue] ?: canonicalValue
        "priority" -> PRIORITY_ZH[canonicalValue] ?: canonicalValue
        "folder" -> FOLDER_ZH[canonicalValue] ?: quoteValue(canonicalValue)
        "after", "before" -> dateToZh(canonicalValue)
        else -> quoteValue(canonicalValue)
    }
}

/** Whether a value matches what was typed (English, Chinese and display names all count). */
fun valueMatches(typed: String, vararg names: String?): Boolean {
    val w = typed.trim().lowercase()
    if (w.isEmpty()) return true
    return names.any { it?.lowercase()?.contains(w) == true }
}

// ---- fixed queries used by the navigation tree ----

fun categoryQuery(category: String) = "category:$category"

private val CATEGORY_QUERY = Regex("^category:(\\w+)$")

fun categoryOfQuery(q: String?): String? = q?.let { CATEGORY_QUERY.find(it)?.groupValues?.get(1) }

/** Label filter; names with whitespace get quotes. */
fun labelQuery(name: String) = if (name.any { it.isWhitespace() }) "label:\"$name\"" else "label:$name"

private val LABEL_QUERY = Regex("^label:(?:\"([^\"]+)\"|(\\S+))$")

fun labelOfQuery(q: String?): String? = q?.let { LABEL_QUERY.find(it) }?.let { m -> m.groups[1]?.value ?: m.groups[2]?.value }

/** Needs a reply: AI judged it needs one and the user has not answered. */
const val NEEDS_REPLY_QUERY = "is:needs-reply -is:answered"
