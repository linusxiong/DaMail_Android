package app.damail.android.core.ui.theme

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

/**
 * The default palette, modelled on the iOS system colors (ADR 0028). Two page colors:
 *  - `background`: plain pages, where content runs edge to edge (thread list, message, composer, chat). White / black.
 *  - `surface`: grouped pages, where content sits in rounded cards (mailboxes, settings, overview). Grey / black.
 * Cards are `surfaceContainer`. Secondary text is darker than iOS's own (5:1 on white instead of 3.5:1).
 */
internal val AppleLightColors: Colors =
    lightColorScheme(
        primary = Color(0xFF007AFF),
        primaryVariant = Color(0xFF007AFF),
        onPrimaryVariant = Color(0xFFB3D7FF),
        error = Color(0xFFFF3B30),
        errorContainer = Color(0xFFFFEDEC),
        disabledPrimary = Color(0xFFB3D7FF),
        disabledPrimaryButton = Color(0xFFB3D7FF),
        disabledPrimarySlider = Color(0xFFB3D7FF),
        primaryContainer = Color(0xFF3395FF),
        secondary = Color(0xFFE4E4E9),
        secondaryVariant = Color(0xFFEEEEF2),
        onSecondaryVariant = Color(0xFF1C1C1E),
        secondaryContainer = Color(0xFFEEEEF2),
        onSecondaryContainer = Color(0xFF8E8E93),
        secondaryContainerVariant = Color(0xFFEEEEF2),
        onSecondaryContainerVariant = Color(0xFF8E8E93),
        tertiaryContainer = Color(0xFFE5F1FF),
        onTertiaryContainer = Color(0xFF007AFF),
        tertiaryContainerVariant = Color(0xFFE5F1FF),
        background = Color.White,
        surface = Color(0xFFF2F2F7),
        surfaceVariant = Color.White,
        onSurfaceVariantSummary = Color(0xFF6C6C70),
        onSurfaceVariantActions = Color(0xFF8E8E93),
        surfaceContainer = Color.White,
        onSurfaceContainerVariant = Color(0xFF8E8E93),
        surfaceContainerHigh = Color(0xFFE9E9EE),
        onSurfaceContainerHigh = Color(0xFF8E8E93),
        surfaceContainerHighest = Color(0xFFE9E9EE),
        outline = Color(0xFFD1D1D6),
        dividerLine = Color(0xFFDEDEE2),
    )

internal val AppleDarkColors: Colors =
    darkColorScheme(
        primary = Color(0xFF0A84FF),
        primaryVariant = Color(0xFF0A84FF),
        error = Color(0xFFFF453A),
        errorContainer = Color(0xFF3A1512),
        primaryContainer = Color(0xFF409CFF),
        secondary = Color(0xFF48484A),
        secondaryVariant = Color(0xFF2C2C2E),
        secondaryContainer = Color(0xFF2C2C2E),
        secondaryContainerVariant = Color(0xFF3A3A3C),
        background = Color.Black,
        surface = Color.Black,
        onSurface = Color.White,
        surfaceVariant = Color(0xFF1C1C1E),
        onSurfaceVariantSummary = Color(0xFF98989F),
        onSurfaceVariantActions = Color(0xFF8E8E93),
        surfaceContainer = Color(0xFF1C1C1E),
        onSurfaceContainer = Color.White,
        onSurfaceContainerVariant = Color(0xFF8E8E93),
        surfaceContainerHigh = Color(0xFF2C2C2E),
        onSurfaceContainerHigh = Color(0xFF8E8E93),
        surfaceContainerHighest = Color(0xFF2C2C2E),
        dividerLine = Color(0xFF38383A),
    )

/** Fixed accent colors that carry a meaning in the mail UI, the same in every theme (iOS system colors). */
object AppleColors {
    val Blue = Color(0xFF007AFF)
    val Green = Color(0xFF34C759)
    val Orange = Color(0xFFFF9500)
    val Red = Color(0xFFFF3B30)
    val Yellow = Color(0xFFFFCC00)
    val Indigo = Color(0xFF5856D6)
    val Purple = Color(0xFFAF52DE)
    val Pink = Color(0xFFFF2D55)
    val Teal = Color(0xFF30B0C7)
    val Gray = Color(0xFF8E8E93)

    /** Flagged mail: the flag, its swipe action and its mailbox. */
    val Flag = Orange
}

/** Color of the page the content sits on (`PageScaffold` provides it): use it for rows that must match the page. */
val LocalPageColor = compositionLocalOf { Color.Unspecified }

/** Color of grouped cards; a bottom sheet raises it so cards stand out from the sheet in the dark theme. */
val LocalGroupColor = compositionLocalOf { Color.Unspecified }
