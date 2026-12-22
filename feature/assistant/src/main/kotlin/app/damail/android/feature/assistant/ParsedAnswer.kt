package app.damail.android.feature.assistant

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mikepenz.markdown.model.ReferenceLinkHandler
import com.mikepenz.markdown.model.State
import com.mikepenz.markdown.model.parseMarkdown
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.intellij.markdown.IElementType
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.ast.CompositeASTNode
import org.intellij.markdown.ast.LeafASTNode
import org.intellij.markdown.ast.getTextInNode
import org.intellij.markdown.ast.impl.ListCompositeNode

/**
 * A piece of an answer that is drawn on its own: a top-level block (a paragraph, a table), or one item of a top-level
 * list. [node]'s offsets point into [content]; [gap] is the space above it.
 *
 * Compared by instance: while an answer is written, the pieces that did not change are handed on from one version to the
 * next ([ParsedAnswer.reusing]), so Compose skips them and only the end of the answer is composed and laid out again.
 */
internal class AnswerBlock(val node: ASTNode, val content: String, val gap: Dp) {
    /** The same markdown at the same place: it cannot have been parsed any differently. */
    fun sameAs(other: AnswerBlock): Boolean = node.type == other.node.type &&
        node.startOffset == other.node.startOffset &&
        node.endOffset == other.node.endOffset &&
        gap == other.gap &&
        content.regionMatches(node.startOffset, other.content, node.startOffset, node.endOffset - node.startOffset)
}

/** An answer ready to draw. [links] are the targets of its links by label, for `[label]` references. */
internal class ParsedAnswer(val blocks: List<AnswerBlock>, val links: Map<String, String>) {
    /** This answer with every block that [previous] already had as the same instance. */
    fun reusing(previous: ParsedAnswer?): ParsedAnswer {
        if (previous == null) return this
        return ParsedAnswer(blocks.mapIndexed { i, block -> previous.blocks.getOrNull(i)?.takeIf(block::sameAs) ?: block }, links)
    }
}

/**
 * Finished answers by their text, so a row scrolling into view has its text at once instead of growing a frame later.
 * Answers still being written are never stored (they would only push useful entries out).
 */
internal object MarkdownCache {
    private const val MAX_ENTRIES = 48
    private val entries =
        object : LinkedHashMap<String, ParsedAnswer>(MAX_ENTRIES, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ParsedAnswer>) = size > MAX_ENTRIES
        }

    fun peek(text: String): ParsedAnswer? = synchronized(entries) { entries[text] }

    /** The version of the answer to draw after [previous]. Everything happens on a background thread. */
    suspend fun parse(text: String, streaming: Boolean, previous: ParsedAnswer? = null): ParsedAnswer {
        if (!streaming) peek(text)?.let { return it }
        return withContext(Dispatchers.Default) {
            val parsed = parseAnswer(text, streaming)
            // Stored without the blocks of earlier versions: each of those holds on to the text it came from.
            if (!streaming) synchronized(entries) { entries[text] = parsed }
            parsed.reusing(previous)
        }
    }

    /** Parses finished answers ahead of their rows, first ones first. */
    suspend fun prepare(texts: List<String>) {
        for (text in texts.take(MAX_ENTRIES)) if (text.isNotEmpty()) parse(text, streaming = false)
    }
}

/**
 * The parsed form of [text], which may grow; null until the first version is ready. One coroutine parses one version
 * after the other and always takes the newest text next: restarting the parse on every change would never finish one
 * once parsing takes longer than the pause between two changes.
 */
@Composable
internal fun rememberParsedAnswer(
    text: String,
    streaming: Boolean,
    links: AnswerLinks,
    parse: suspend (String, Boolean, ParsedAnswer?) -> ParsedAnswer = MarkdownCache::parse,
): ParsedAnswer? {
    var answer by remember { mutableStateOf(if (streaming) null else MarkdownCache.peek(text)?.also { links.update(it.links) }) }
    val latest by rememberUpdatedState(text to streaming)
    LaunchedEffect(links) {
        snapshotFlow { latest }.collect { (text, streaming) ->
            val next = parse(text, streaming, answer)
            links.update(next.links)
            answer = next
        }
    }
    return answer
}

/** Parses an answer into its blocks; citations become numbered links ([withCitationLinks]). */
internal fun parseAnswer(text: String, streaming: Boolean): ParsedAnswer {
    val links = LinkTargets()
    val parsed = parseMarkdown(withCitationLinks(text, streaming), referenceLinkHandler = links)
    val blocks = if (parsed is State.Success) blocksOf(parsed.node, parsed.content) else emptyList()
    return ParsedAnswer(blocks, links.targets)
}

private fun blocksOf(document: ASTNode, content: String): List<AnswerBlock> = buildList {
    var previous: IElementType? = null
    document.children.forEach { node ->
        if (node.type == MarkdownTokenTypes.EOL) return@forEach
        val gap = previous?.let { blockGap(it, node.type) } ?: 0.dp
        node.pieces(content).forEachIndexed { i, piece -> add(AnswerBlock(piece, content, if (i == 0) gap else 0.dp)) }
        previous = node.type
    }
}

/**
 * A list as one list per item (their own padding is all the space between them), any other block as it is. A numbered
 * list only when its numbers are written out in order: an item on its own is drawn with the number in its text.
 */
private fun ASTNode.pieces(content: String): List<ASTNode> {
    val items = if (this is ListCompositeNode) children.filter { it.type == MarkdownElementTypes.LIST_ITEM } else emptyList()
    val separate = items.size > 1 && (type == MarkdownElementTypes.UNORDERED_LIST || items.numberedInOrder(content))
    return if (separate) items.map { ListCompositeNode(type, listOf(it)) } else listOf(alone())
}

private fun List<ASTNode>.numberedInOrder(content: String): Boolean {
    val numbers = map { item -> item.getTextInNode(content).takeWhile(Char::isDigit).toString().toIntOrNull() }
    val first = numbers.first() ?: return false
    return numbers.withIndex().all { (i, number) -> number == first + i }
}

/** This node without the way up to its document: a block that is kept must not keep the tree of its whole version. */
private fun ASTNode.alone(): ASTNode = when (this) {
    is ListCompositeNode -> ListCompositeNode(type, children)
    is CompositeASTNode -> CompositeASTNode(type, children)
    else -> LeafASTNode(type, startOffset, endOffset)
}

private val HEADINGS =
    setOf(
        MarkdownElementTypes.ATX_1,
        MarkdownElementTypes.ATX_2,
        MarkdownElementTypes.ATX_3,
        MarkdownElementTypes.ATX_4,
        MarkdownElementTypes.ATX_5,
        MarkdownElementTypes.ATX_6,
        MarkdownElementTypes.SETEXT_1,
        MarkdownElementTypes.SETEXT_2,
    )

/** Space between two neighbouring blocks: a heading gets more above it and sits close to what it introduces. */
internal fun blockGap(previous: IElementType, next: IElementType): Dp = when {
    next in HEADINGS -> HEADING_GAP_ABOVE
    previous in HEADINGS -> HEADING_GAP_BELOW
    else -> BLOCK_GAP
}

/** Collects the link targets the parser finds. */
private class LinkTargets : ReferenceLinkHandler {
    val targets = mutableMapOf<String, String>()

    override fun store(label: String, destination: String?) {
        if (destination != null) targets[label.lowercase()] = destination
    }

    override fun find(label: String): String = targets[label.lowercase()].orEmpty()
}

/**
 * The link targets of the answer on screen. One instance per row for as long as the answer grows, because the library
 * hands it down in a static composition local: a new one would compose every block again. Each label is watched on its
 * own instead, so a `[label]` whose target arrives later is drawn again and nothing else is.
 */
@Stable
internal class AnswerLinks : ReferenceLinkHandler {
    private var targets = emptyMap<String, String>()
    private val watched = mutableMapOf<String, MutableState<String>>()

    fun update(next: Map<String, String>) {
        targets = next
        watched.forEach { (label, target) -> target.value = next[label].orEmpty() }
    }

    /** The library also stores links while it draws them; the parser has found them all by then. */
    override fun store(label: String, destination: String?) = Unit

    override fun find(label: String): String {
        val key = label.lowercase()
        return watched.getOrPut(key) { mutableStateOf(targets[key].orEmpty()) }.value
    }
}

internal val BLOCK_GAP = 12.dp
private val HEADING_GAP_ABOVE = 20.dp
private val HEADING_GAP_BELOW = 8.dp
