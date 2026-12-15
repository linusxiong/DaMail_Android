package app.damail.android.crash

import androidx.compose.runtime.Composable

/** Release builds have no crash triggers: this is the whole release side of `src/debug`'s tools. */
internal val debugCrashTools: (@Composable () -> Unit)? = null
