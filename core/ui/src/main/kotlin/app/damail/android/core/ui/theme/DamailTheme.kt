package app.damail.android.core.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import app.damail.android.core.data.settings.ThemeMode
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

/** DaMail's brand blue, used as the Monet seed when the system provides no wallpaper colors. */
val BrandBlue = Color(0xFF1677FF)

@Composable
fun DamailTheme(themeMode: ThemeMode = ThemeMode.System, dynamicColor: Boolean = true, content: @Composable () -> Unit) {
    val mode =
        when (themeMode) {
            ThemeMode.System -> if (dynamicColor) ColorSchemeMode.MonetSystem else ColorSchemeMode.System
            ThemeMode.Light -> if (dynamicColor) ColorSchemeMode.MonetLight else ColorSchemeMode.Light
            ThemeMode.Dark -> if (dynamicColor) ColorSchemeMode.MonetDark else ColorSchemeMode.Dark
        }
    val controller = remember(mode) { ThemeController(mode, keyColor = if (dynamicColor) null else BrandBlue) }
    MiuixTheme(controller = controller, content = content)
}
