package app.damail.android.core.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color

/**
 * Status colors miuix has no slot for: "everything is fine" green and "needs a look" amber. Brighter
 * in the dark theme so a small dot keeps its contrast on a near-black card. Error and in-progress use
 * the theme's own `error` and `primary`.
 */
object StatusColors {
    val success: Color
        @Composable @ReadOnlyComposable
        get() = if (LocalDarkTheme.current) SuccessDark else SuccessLight

    val warning: Color
        @Composable @ReadOnlyComposable
        get() = if (LocalDarkTheme.current) WarningDark else WarningLight
}

private val SuccessLight = Color(0xFF34C759)
private val SuccessDark = Color(0xFF30D158)
private val WarningLight = Color(0xFFFF9500)
private val WarningDark = Color(0xFFFF9F0A)
