package app.damail.android.core.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/**
 * [value], or the last one there was. For what an alert is about: it is set to null to close the alert, and the words must
 * not change while that animates.
 */
@Composable
fun <T : Any> rememberLast(value: T?): T? {
    val last = remember { arrayOfNulls<Any>(1) }
    if (value != null) last[0] = value
    @Suppress("UNCHECKED_CAST")
    return last[0] as T?
}
