package app.damail.android.feature.reader.ui

import android.content.res.Resources
import androidx.annotation.StringRes
import app.damail.android.core.model.SecuritySignal
import app.damail.android.feature.reader.R
import app.damail.android.feature.reader.security.LinkWarning

/** Signals that alone are not worth a banner (they only add up with others), as on the web. */
private val WEAK_SIGNALS = setOf("first_contact", "urgency")

/** The banner shows for suspicious/dangerous mail unless every signal is a weak one. */
internal fun SecuritySignal.isWeak(): Boolean = code in WEAK_SIGNALS

private class SignalText(@StringRes val res: Int, val params: List<String>)

private val SIGNALS: Map<String, SignalText> =
    mapOf(
        "brand_name" to SignalText(R.string.reader_signal_brand_name, listOf("brand", "domain")),
        "brand_subject" to SignalText(R.string.reader_signal_brand_subject, listOf("brand", "domain")),
        "display_address" to SignalText(R.string.reader_signal_display_address, listOf("shown", "domain")),
        "sender_lookalike" to SignalText(R.string.reader_signal_sender_lookalike, listOf("domain", "brand")),
        "auth_dmarc_fail" to SignalText(R.string.reader_signal_auth_dmarc_fail, listOf("domain")),
        "auth_fail" to SignalText(R.string.reader_signal_auth_fail, listOf("domain")),
        "reply_to_freemail" to SignalText(R.string.reader_signal_reply_to_freemail, listOf("domain")),
        "link_hosted" to SignalText(R.string.reader_signal_link_hosted, listOf("host")),
        "link_lookalike" to SignalText(R.string.reader_signal_link_lookalike, listOf("host", "brand")),
        "link_ip" to SignalText(R.string.reader_signal_link_ip, listOf("host")),
        "link_userinfo" to SignalText(R.string.reader_signal_link_userinfo, listOf("host")),
        "link_punycode" to SignalText(R.string.reader_signal_link_punycode, listOf("host")),
        "link_mismatch" to SignalText(R.string.reader_signal_link_mismatch, listOf("shown", "host")),
        "link_shortener" to SignalText(R.string.reader_signal_link_shortener, listOf("host")),
        "attachment_executable" to SignalText(R.string.reader_signal_attachment_executable, listOf("filename")),
        "attachment_double_ext" to SignalText(R.string.reader_signal_attachment_double_ext, listOf("filename")),
        "attachment_html" to SignalText(R.string.reader_signal_attachment_html, listOf("filename")),
        "attachment_macro" to SignalText(R.string.reader_signal_attachment_macro, listOf("filename")),
        "urgency" to SignalText(R.string.reader_signal_urgency, emptyList()),
        "first_contact" to SignalText(R.string.reader_signal_first_contact, emptyList()),
    )

/** One sentence for a detection signal; unknown codes (newer servers) show the code itself. */
internal fun Resources.signalText(signal: SecuritySignal): String {
    if (signal.code == "ai_reason") return signal.params["reason"].orEmpty()
    val text = SIGNALS[signal.code] ?: return signal.code
    val args = text.params.map { signal.params[it].orEmpty() }.toTypedArray()
    return getString(text.res, *args)
}

private val FLAGS: Map<String, Int> =
    mapOf(
        "hosted" to R.string.reader_flag_hosted,
        "lookalike" to R.string.reader_flag_lookalike,
        "ip" to R.string.reader_flag_ip,
        "userinfo" to R.string.reader_flag_userinfo,
        "punycode" to R.string.reader_flag_punycode,
        "shortener" to R.string.reader_flag_shortener,
    )

/** Reasons shown in the confirmation before a risky link opens. */
internal fun Resources.linkReasons(warning: LinkWarning): List<String> = buildList {
    if (warning.dangerousMail) add(getString(R.string.reader_link_dangerous))
    for (flag in warning.flags) {
        if (flag == "mismatch") {
            add(getString(R.string.reader_flag_mismatch, warning.shownHost.orEmpty(), warning.host))
        } else {
            FLAGS[flag]?.let { add(getString(it)) }
        }
    }
}
