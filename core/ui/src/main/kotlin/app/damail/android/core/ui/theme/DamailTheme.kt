package app.damail.android.core.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import app.damail.android.core.data.settings.AppSettings
import app.damail.android.core.data.settings.ThemeMode
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

/** DaMail's brand blue (the launcher icon color). Not a theme color. */
val BrandBlue = Color(0xFF1677FF)

/** Whether blurred top bars and glass bottom tabs are drawn (Appearance, blur). Plain surfaces when false. */
val LocalBlurEnabled = staticCompositionLocalOf { false }

/** Whether the effective theme (the chosen mode, or the system when following it) is dark. */
val LocalDarkTheme = staticCompositionLocalOf { false }

/**
 * App theme: the iOS-like palette by default ([AppleLightColors] / [AppleDarkColors], ADR 0028);
 * [dynamicColor] switches to Monet (wallpaper colors, or [keyColor] as the
 * seed when it is not 0); [pureBlack] makes the dark page background black.
 *
 * [blur] only publishes [LocalBlurEnabled]; it is off by default so tests and previews draw plain
 * surfaces. `MainActivity` passes the stored setting.
 */
@Composable
fun DamailTheme(
    themeMode: ThemeMode = ThemeMode.System,
    dynamicColor: Boolean = false,
    keyColor: Int = 0,
    pureBlack: Boolean = false,
    blur: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark =
        when (themeMode) {
            ThemeMode.System -> isSystemInDarkTheme()
            ThemeMode.Light -> false
            ThemeMode.Dark -> true
        }
    val seed = if (dynamicColor && keyColor != 0) Color(keyColor) else null
    val controller =
        remember(dynamicColor, dark, seed) {
            ThemeController(
                colorSchemeMode =
                when {
                    dynamicColor && dark -> ColorSchemeMode.MonetDark
                    dynamicColor -> ColorSchemeMode.MonetLight
                    dark -> ColorSchemeMode.Dark
                    else -> ColorSchemeMode.Light
                },
                lightColors = AppleLightColors,
                darkColors = AppleDarkColors,
                keyColor = seed,
                isDark = dark,
            )
        }
    SystemBarIcons(dark)
    MiuixTheme(controller = controller) {
        val colors = MiuixTheme.colorScheme
        // A nested theme re-provides the (mutable) color holder with the black page applied.
        val themed: @Composable () -> Unit = {
            CompositionLocalProvider(LocalDarkTheme provides dark, LocalBlurEnabled provides blur, content = content)
        }
        if (pureBlack && dark) {
            MiuixTheme(colors = colors.copy(background = Color.Black, surface = Color.Black), content = themed)
        } else {
            themed()
        }
    }
}

/** Theme from the stored [AppSettings]. */
@Composable
fun DamailTheme(settings: AppSettings, content: @Composable () -> Unit) {
    DamailTheme(
        themeMode = settings.themeMode,
        dynamicColor = settings.dynamicColor,
        keyColor = settings.keyColor,
        pureBlack = settings.pureBlack,
        blur = settings.blur,
        content = content,
    )
}

/**
 * Status and navigation bar icons follow the effective theme, not the system's: a dark app theme on
 * a light system (or the reverse) would otherwise leave dark icons on a dark bar. `enableEdgeToEdge`
 * in `MainActivity` only follows the system.
 */
@Composable
private fun SystemBarIcons(dark: Boolean) {
    val view = LocalView.current
    val context = LocalContext.current
    if (view.isInEditMode) return
    SideEffect {
        val window = context.findActivity()?.window ?: return@SideEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
