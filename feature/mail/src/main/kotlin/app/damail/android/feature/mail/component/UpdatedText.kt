package app.damail.android.feature.mail.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.damail.android.core.ui.util.Dates
import app.damail.android.feature.mail.R
import app.damail.android.feature.mail.data.MailNav
import kotlinx.coroutines.delay
import java.time.Instant

private const val MINUTE = 60_000L
private const val HOUR = 60 * MINUTE
private const val DAY = 24 * HOUR

/** How long ago the mail was brought up to date, in the steps the subtitle shows. */
internal sealed interface UpdateAge {
    data object JustNow : UpdateAge

    data class Minutes(val n: Int) : UpdateAge

    data class Hours(val n: Int) : UpdateAge

    /** A day or more: the date says more than a number of hours. */
    data object Older : UpdateAge
}

/** A server clock ahead of the phone's gives a negative age: that is "just now" as well. */
internal fun updateAge(at: Long, now: Long): UpdateAge {
    val age = now - at
    return when {
        age < MINUTE -> UpdateAge.JustNow
        age < HOUR -> UpdateAge.Minutes((age / MINUTE).toInt())
        age < DAY -> UpdateAge.Hours((age / HOUR).toInt())
        else -> UpdateAge.Older
    }
}

/** Time until [updateAge] can change: the next full minute since [at]. */
internal fun nextAgeChange(at: Long, now: Long): Long = MINUTE - (now - at).coerceAtLeast(0) % MINUTE

/** The latest sync of the mailboxes in use (disabled ones no longer sync), or of [accountId] alone. */
internal fun lastUpdated(nav: MailNav, accountId: Long? = null): Instant? {
    val accounts = if (accountId != null) nav.accounts.filter { it.id == accountId } else nav.accounts.filter { it.enabled }
    return accounts.mapNotNull { account -> Dates.parse(account.lastSyncAt)?.toInstant() }.maxOrNull()
}

/**
 * Subtitle of mail pages, as in Apple's Mail: "Updated just now", "Updated 3 minutes ago", or "Syncing…" while
 * [syncing]. It keeps counting while the page is on screen. Empty until a mailbox has synced once.
 */
@Composable
internal fun updatedText(nav: MailNav, syncing: Boolean = false, accountId: Long? = null): String {
    val at = remember(nav, accountId) { lastUpdated(nav, accountId) }
    if (syncing) return stringResource(R.string.mail_updating)
    if (at == null) return ""
    val millis = at.toEpochMilli()
    // Only the step is state: the page recomposes when the text changes, not on every tick.
    var age by remember(millis) { mutableStateOf(updateAge(millis, System.currentTimeMillis())) }
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(millis, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val now = System.currentTimeMillis()
                age = updateAge(millis, now)
                delay(nextAgeChange(millis, now))
            }
        }
    }
    return when (val step = age) {
        UpdateAge.JustNow -> stringResource(R.string.mail_updated_now)
        is UpdateAge.Minutes -> pluralStringResource(R.plurals.mail_updated_minutes, step.n, step.n)
        is UpdateAge.Hours -> pluralStringResource(R.plurals.mail_updated_hours, step.n, step.n)
        UpdateAge.Older -> stringResource(R.string.mail_updated_on, Dates.short(at.toString()))
    }
}
