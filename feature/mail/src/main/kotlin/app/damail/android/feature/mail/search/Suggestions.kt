package app.damail.android.feature.mail.search

import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.data.isInbox

/** Quick filters offered while the cursor is on blank space; one tap toggles the condition and searches. */
internal val QuickFilters =
    listOf("is:unread", "is:starred", "has:attachment", "is:needs-reply", "is:risky", "after:today", "after:7d", "after:30d")

private val SpecialFolders = listOf("inbox", "sent", "drafts", "archive", "junk", "trash")
private val DateValues = listOf("today", "yesterday", "7d", "30d", "3m", "1y")
private val IsValues = listOf("unread", "read", "starred", "answered", "needs-reply", "risky", "dangerous", "suspicious")
private val HasValues = listOf("attachment", "code")
private val Priorities = listOf("high", "normal", "low")
private val BuiltInCategories =
    listOf("important", "work", "personal", "finance", "verification", "shipping", "notification", "social", "marketing", "spam")

/** Most entries for values that can be many (folders, labels, contacts). Categories are always listed in full. */
private const val MAX_PER_GROUP = 8

internal enum class SuggestionKind {
    /** Runs [Suggestion.insert] as the whole query: the typed text as it is, or with the word looked up in one field. */
    Run,

    /** A quick filter. */
    Quick,

    /** A recent search; [Suggestion.insert] is the English query. */
    History,

    /** A condition name (`from:`) or status word (`is:unread`) to insert at the cursor. */
    Key,

    /** A value for the prefix at the cursor. */
    Value,
}

internal data class Suggestion(
    val kind: SuggestionKind,
    /** Text to insert at the cursor (Key, Value) or the query to run (History). */
    val insert: String,
    /** The English prefix or condition it stands for (`from:`, `is:unread`, `finance`). */
    val canonical: String,
    /** Which prefix a Value belongs to (`category`, `folder`, …). */
    val valueKey: String? = null,
    /** Display text when it is data (names of mailboxes, labels, categories, custom folders). Null: the UI uses its own strings. */
    val label: String? = null,
    val desc: String? = null,
    /** Server color name or `#rrggbb` for the dot. */
    val color: String? = null,
    /** Quick filter already in the query. */
    val on: Boolean = false,
)

internal enum class GroupKind { Run, Quick, Recent, Keys, Values }

internal data class SuggestionGroup(
    val kind: GroupKind,
    /** Prefix of a Values group (`category`, `from`, …). */
    val key: String?,
    val items: List<Suggestion>,
)

/** Fields a typed word is offered for, before the completions. */
private val WordFields = listOf("from", "subject")

/**
 * The searches the typed text stands for: the text as it is, and the word at the cursor as a sender or in the subject.
 * [Suggestion.canonical] is the field (empty for the plain search), [Suggestion.label] the text to show.
 */
internal fun wordSearches(input: String, cursor: Int): SuggestionGroup? {
    val word = wordAt(input, cursor)
    // Nothing to run yet after a bare prefix ("from:").
    if (word.text.isEmpty() || (word.rawKey != null && word.text.last() in ":：")) return null
    val items = ArrayList<Suggestion>(1 + WordFields.size)
    items += Suggestion(SuggestionKind.Run, input.trim(), canonical = "", label = input.trim())
    // Not for a word that already is a condition ("未读", "from:a"), negated or an open quote.
    if (word.rawKey == null && !word.neg && !word.inQuote && normalizeQuery(word.text) == word.text) {
        WordFields.mapTo(items) { key ->
            val query = replaceWord(input, word.start, word.end, "$key:${word.text}").value.trim()
            Suggestion(SuggestionKind.Run, query, canonical = key, label = word.text)
        }
    }
    return SuggestionGroup(GroupKind.Run, null, items)
}

/**
 * What to suggest for the word under the cursor, like the web search box: recent searches and quick
 * filters on blank space, condition names while typing a word, values after a prefix.
 */
internal fun suggestions(input: String, cursor: Int, lang: SearchLang, nav: MailNav, history: List<String>): List<SuggestionGroup> {
    val word = wordAt(input, cursor)
    if (word.inQuote) return emptyList()
    val neg = if (word.neg) "-" else ""

    if (word.text.isEmpty()) {
        val groups = ArrayList<SuggestionGroup>(2)
        if (input.isBlank() && history.isNotEmpty()) {
            groups += SuggestionGroup(GroupKind.Recent, null, history.map { Suggestion(SuggestionKind.History, it, it) })
        }
        groups +=
            SuggestionGroup(GroupKind.Quick, null, QuickFilters.map { Suggestion(SuggestionKind.Quick, it, it, on = hasToken(input, it)) })
        return groups
    }

    if (word.rawKey == null) {
        val typed = word.text.removePrefix("-")
        val items = keyOptions(typed).map { Suggestion(SuggestionKind.Key, neg + it.insert, it.canonical) }
        return if (items.isEmpty()) emptyList() else listOf(SuggestionGroup(GroupKind.Keys, null, items))
    }

    val key = word.key ?: return emptyList()
    val typed = word.value
    val valueLang = if (isZhText(word.rawKey)) SearchLang.Zh else SearchLang.En
    val prefix = "$neg${word.rawKey}:"
    fun value(
        canonical: String,
        label: String? = null,
        desc: String? = null,
        color: String? = null,
        insert: String = prefix +
            valueSpelling(key, canonical, valueLang),
    ) = Suggestion(SuggestionKind.Value, insert, canonical, valueKey = key, label = label, desc = desc, color = color)

    val items: List<Suggestion> =
        when (key) {
            "category" -> {
                val keys = nav.categories.map { it.key }.ifEmpty { BuiltInCategories }
                keys
                    .filter { valueMatches(typed, it, CATEGORY_ZH[it], nav.categoryName(it)) }
                    .map { value(it, label = nav.categoryName(it), color = nav.categoryColor(it)) }
            }

            "priority" -> Priorities.filter { valueMatches(typed, it, PRIORITY_ZH[it]) }.map { value(it) }

            "folder" -> {
                val special = SpecialFolders.filter { valueMatches(typed, it, FOLDER_ZH[it]) }.map { value(it) }
                val seen = HashSet<String>()
                val custom =
                    nav.folders
                        .filter { it.specialUse == null && !it.isInbox() && valueMatches(typed, it.name, it.path) }
                        .filter { seen.add(it.name) }
                        .map { f ->
                            value(
                                f.name,
                                label = f.name,
                                desc = nav.accountById[f.accountId]?.name,
                                insert =
                                prefix + quoteValue(f.name),
                            )
                        }
                (special + custom).take(MAX_PER_GROUP)
            }

            "account" ->
                nav.accounts
                    .filter { valueMatches(typed, it.name, it.email, it.provider) }
                    .map { a ->
                        value(
                            a.email,
                            label = a.name.ifBlank { a.email },
                            desc = a.email,
                            color = a.color,
                            insert =
                            prefix + quoteValue(a.email),
                        )
                    }
                    .take(MAX_PER_GROUP)

            "label" ->
                nav.labels
                    .filter { l -> valueMatches(typed, l.name, *l.names.values.toTypedArray()) }
                    .map { l ->
                        val name = l.names[if (lang == SearchLang.Zh) "zh-CN" else "en"]?.takeIf(String::isNotBlank) ?: l.name
                        value(name, label = name, color = l.color, insert = prefix + quoteValue(name))
                    }
                    .take(MAX_PER_GROUP)

            "after", "before" ->
                DateValues
                    .filter { valueMatches(typed, it, valueSpelling(key, it, SearchLang.Zh)) }
                    .map { value(it) }

            "is", "has" ->
                (if (key == "is") IsValues else HasValues)
                    .filter { valueMatches(typed, it) }
                    .map { Suggestion(SuggestionKind.Value, "$neg$key:$it", "$key:$it", valueKey = key) }

            // Contacts would need a server round trip per keystroke; the typed text is searched as is.
            else -> emptyList()
        }
    return if (items.isEmpty()) emptyList() else listOf(SuggestionGroup(GroupKind.Values, key, items))
}
