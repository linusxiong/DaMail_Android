package app.damail.android.feature.reader.html

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Decides what a WebView sub-resource request may do. Everything the sender can embed ends up here
 * (`shouldInterceptRequest`), so this is the second line behind the CSP.
 */
sealed interface ResourceDecision {
    /** Answer with the message's own attachment [index], fetched through the authenticated client. */
    data class ServeInline(val index: Int) : ResourceDecision

    /** Let the WebView load it itself: only reachable after the user chose "load images" for this message. */
    data object Allow : ResourceDecision

    data object Block : ResourceDecision
}

class ResourcePolicy(
    private val messageId: Long,
    /** Attachment indexes the document references through `cid:`. */
    private val inlineIndexes: Set<Int>,
    private val allowRemote: Boolean,
) {
    fun decide(url: String): ResourceDecision {
        if (url.startsWith("data:", ignoreCase = true)) return ResourceDecision.Allow
        val parsed = url.toHttpUrlOrNull() ?: return ResourceDecision.Block
        if (parsed.host == HtmlPreparer.INLINE_HOST) {
            val segments = parsed.pathSegments
            val index = segments.getOrNull(INDEX_SEGMENT)?.toIntOrNull()
            val matches =
                segments.size == PATH_SEGMENTS &&
                    segments[0] == "api" &&
                    segments[1] == "v1" &&
                    segments[2] == "messages" &&
                    segments[3] == messageId.toString() &&
                    segments[4] == "attachments"
            return if (matches && index != null && index in inlineIndexes) ResourceDecision.ServeInline(index) else ResourceDecision.Block
        }
        // Never in clear text. A document without an address has no mixed content check that would see to it.
        return if (allowRemote && parsed.isHttps) ResourceDecision.Allow else ResourceDecision.Block
    }

    private companion object {
        const val PATH_SEGMENTS = 6
        const val INDEX_SEGMENT = 5
    }
}

/** Image types an inline (`cid:`) attachment may be shown as. SVG is left out on purpose. */
private val INLINE_IMAGE = Regex("""image/(png|jpe?g|gif|webp|bmp|avif|x-icon|vnd\.microsoft\.icon)""", RegexOption.IGNORE_CASE)

/**
 * MIME type to answer an inline image request with, or null to refuse it. The server answers
 * `application/octet-stream` for types it does not preview inline, so the type the mail declared is
 * the fallback; both must be on the image allow-list.
 */
fun inlineImageType(responseType: String?, declaredType: String?): String? {
    val fromResponse = responseType?.substringBefore(';')?.trim()
    if (fromResponse != null && INLINE_IMAGE.matches(fromResponse)) return fromResponse.lowercase()
    val declared = declaredType?.substringBefore(';')?.trim()
    return declared?.takeIf { INLINE_IMAGE.matches(it) }?.lowercase()
}
