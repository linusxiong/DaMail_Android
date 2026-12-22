package app.damail.android.core.data.settings

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** Icons a tab over the inbox can have. Stored by name: append only, never rename. */
enum class InboxTabIcon {
    Transactions,
    Updates,
    Promotions,
    Person,
    Group,
    Calendar,
    Receipt,
    Shipping,
    Payments,
    Key,
    Flag,
    Label,
    Folder,
    Code,
    Important,
}

/** Colors a tab over the inbox can have. Stored by name: append only, never rename. */
enum class InboxTabColor { Green, Indigo, Pink, Orange, Red, Yellow, Purple, Teal, Blue, Gray }

/**
 * A tab over the inbox that the user can change (ADR 0029). "Primary" before and "All Mail" behind them are fixed and not
 * stored. A mail is in exactly one of them or in "Primary": see [tabOf]. A category or a label belongs to one tab at most;
 * [withTab] sees to it.
 */
@Serializable
data class InboxTabSpec(
    /** One of the [DefaultInboxTabs]' ids, or a random one. */
    val id: String,
    /** Null: a default tab under its own, translated name. */
    val name: String? = null,
    val icon: InboxTabIcon = InboxTabIcon.Label,
    val color: InboxTabColor = InboxTabColor.Blue,
    /** Keys of the server's AI categories, e.g. `finance`. */
    val categories: Set<String> = emptySet(),
    /** Ids of the server's labels. */
    val labels: Set<Long> = emptySet(),
)

const val TAB_TRANSACTIONS = "transactions"
const val TAB_UPDATES = "updates"
const val TAB_PROMOTIONS = "promotions"

val DefaultInboxTabs: List<InboxTabSpec> =
    listOf(
        InboxTabSpec(TAB_TRANSACTIONS, null, InboxTabIcon.Transactions, InboxTabColor.Green, setOf("finance", "shipping")),
        InboxTabSpec(TAB_UPDATES, null, InboxTabIcon.Updates, InboxTabColor.Indigo, setOf("notification", "social")),
        InboxTabSpec(TAB_PROMOTIONS, null, InboxTabIcon.Promotions, InboxTabColor.Pink, setOf("marketing")),
    )

/** More would not be found in the row of tabs any more. */
const val MAX_INBOX_TABS = 8

/**
 * The tab a mail belongs to; null: "Primary". A label wins over the category, because someone put it there or wrote the rule
 * for it, while the category is the AI's guess. With labels of several tabs the first tab counts.
 */
fun List<InboxTabSpec>.tabOf(category: String?, labels: Collection<Long>): InboxTabSpec? =
    firstOrNull { tab -> labels.any { it in tab.labels } } ?: category?.let { c -> firstOrNull { c in it.categories } }

/** Adds [tab] or replaces the one with its id. What it claims is taken from the others. */
fun List<InboxTabSpec>.withTab(tab: InboxTabSpec): List<InboxTabSpec> {
    val others = map { if (it.id == tab.id) tab else it.copy(categories = it.categories - tab.categories, labels = it.labels - tab.labels) }
    return if (any { it.id == tab.id }) others else others + tab
}

private val json = Json {
    ignoreUnknownKeys = true
    // An icon or color of a later version of the app.
    coerceInputValues = true
}

internal fun encodeInboxTabs(tabs: List<InboxTabSpec>): String = json.encodeToString(ListSerializer(InboxTabSpec.serializer()), tabs)

/** The defaults when nothing is stored or it cannot be read; an empty list is a choice. */
internal fun decodeInboxTabs(stored: String?): List<InboxTabSpec> {
    if (stored == null) return DefaultInboxTabs
    return runCatching {
        json.decodeFromString(ListSerializer(InboxTabSpec.serializer()), stored).distinctBy { it.id }
    }.getOrDefault(DefaultInboxTabs)
}
