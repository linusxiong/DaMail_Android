package app.damail.android.feature.settings.notifications

import app.damail.android.core.network.DamailJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import java.nio.charset.CharacterCodingException

/** What to do with one push message. */
sealed interface PushAction {
    /** New mail: run the normal check now (it decides what is new, and what to show). */
    data object CheckMail : PushAction

    /** Any other server event: show it as it is, as its own notification ([id] tells events apart). */
    data class ShowEvent(val title: String, val body: String, val id: Int) : PushAction

    /** Not ours, not readable, or empty. */
    data object Ignore : PushAction
}

/** The part of the server's push body the app reads (`{event, title, body, url?, copy?, data?, timestamp}`). */
@Serializable
private data class PushPayload(val event: String = "", val title: String = "", val body: String = "", val timestamp: String = "")

/**
 * Decides what a push message means (ADR 0026). The connector hands over the decrypted body; anything that is not
 * a decrypted JSON object with an `event` is ignored. Titles and bodies come from the server, so they are cut to a
 * sane size and stripped of control characters before they reach a notification.
 */
object PushMessages {
    /** The distributor limit is 4096 bytes of ciphertext; the server keeps plaintext under 3800. */
    const val MAX_BYTES = 4096
    const val MAX_TITLE = 200
    const val MAX_BODY = 1000

    private val MAIL_EVENTS = setOf("message.received", "message.important")

    fun route(content: ByteArray, decrypted: Boolean): PushAction {
        if (!decrypted || content.isEmpty() || content.size > MAX_BYTES) return PushAction.Ignore
        val payload =
            try {
                DamailJson.decodeFromString(PushPayload.serializer(), content.decodeToString(throwOnInvalidSequence = true))
            } catch (_: SerializationException) {
                return PushAction.Ignore
            } catch (_: IllegalArgumentException) {
                return PushAction.Ignore
            } catch (_: CharacterCodingException) {
                // Not UTF-8.
                return PushAction.Ignore
            }
        val event = payload.event.trim()
        if (event.isEmpty()) return PushAction.Ignore
        if (event in MAIL_EVENTS) return PushAction.CheckMail
        val title = clean(payload.title, MAX_TITLE)
        val body = clean(payload.body, MAX_BODY)
        if (title.isEmpty() && body.isEmpty()) return PushAction.Ignore
        return PushAction.ShowEvent(title, body, eventId(event, payload.timestamp, title, body))
    }

    /**
     * The notification id of an event: the same event delivered twice replaces its own notification, two different
     * events stand side by side. Not a counter: the process may be gone between two events.
     */
    fun eventId(event: String, timestamp: String, title: String, body: String): Int =
        listOf(event, timestamp, title, body).joinToString("\u0000").hashCode() and Int.MAX_VALUE

    private fun clean(text: String, max: Int): String {
        val printable = text.filter { it == '\n' || !it.isISOControl() }.trim()
        return if (printable.length <= max) printable else printable.take(max - 1).trimEnd() + "…"
    }
}
