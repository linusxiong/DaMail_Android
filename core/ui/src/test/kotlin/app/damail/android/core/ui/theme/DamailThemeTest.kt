package app.damail.android.core.ui.theme

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import app.damail.android.core.data.settings.AppSettings
import app.damail.android.core.data.settings.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.MiuixTheme

@RunWith(RobolectricTestRunner::class)
class DamailThemeTest {
    @get:Rule val compose = createComposeRule()

    private class Seen(var colors: Colors? = null, var dark: Boolean? = null, var blur: Boolean? = null)

    private val blue = 0xFF2196F3.toInt()

    /** Composes every theme variant side by side (a test can set its content once) and reports what each one provides. */
    private fun seen(vararg themes: @Composable (@Composable () -> Unit) -> Unit): List<Seen> {
        val result = themes.map { Seen() }
        compose.setContent {
            Column {
                themes.forEachIndexed { i, theme ->
                    theme {
                        result[i].colors = MiuixTheme.colorScheme.copy()
                        result[i].dark = LocalDarkTheme.current
                        result[i].blur = LocalBlurEnabled.current
                    }
                }
            }
        }
        compose.waitForIdle()
        return result
    }

    @Test
    fun `the default is the iOS-like palette`() {
        val (light, dark) =
            seen(
                { DamailTheme(themeMode = ThemeMode.Light, content = it) },
                { DamailTheme(themeMode = ThemeMode.Dark, content = it) },
            )
        assertEquals(AppleLightColors.surface, light.colors!!.surface)
        assertEquals(AppleLightColors.primary, light.colors!!.primary)
        // Plain pages are white, grouped pages grey with white cards on them.
        assertEquals(Color.White, light.colors!!.background)
        assertEquals(Color.White, light.colors!!.surfaceContainer)
        assertNotEquals(light.colors!!.surface, light.colors!!.surfaceContainer)
        assertFalse(light.dark!!)
        assertEquals(AppleDarkColors.primary, dark.colors!!.primary)
        assertEquals(Color.Black, dark.colors!!.background)
        assertTrue(dark.dark!!)
    }

    @Test
    fun `a key color seeds Monet and the default palette ignores it`() {
        val (monet, plain) =
            seen(
                { DamailTheme(themeMode = ThemeMode.Light, dynamicColor = true, keyColor = blue, content = it) },
                { DamailTheme(themeMode = ThemeMode.Light, dynamicColor = false, keyColor = blue, content = it) },
            )
        assertNotEquals(AppleLightColors.primary, monet.colors!!.primary)
        assertEquals(AppleLightColors.primary, plain.colors!!.primary)
    }

    @Test
    fun `pure black blackens the dark page only`() {
        val (black, tinted, light) =
            seen(
                { DamailTheme(ThemeMode.Dark, dynamicColor = true, keyColor = blue, pureBlack = true, content = it) },
                { DamailTheme(ThemeMode.Dark, dynamicColor = true, keyColor = blue, pureBlack = false, content = it) },
                { DamailTheme(ThemeMode.Light, dynamicColor = true, keyColor = blue, pureBlack = true, content = it) },
            )
        assertEquals(Color.Black, black.colors!!.surface)
        assertEquals(Color.Black, black.colors!!.background)
        assertNotEquals(Color.Black, tinted.colors!!.surface)
        assertNotEquals(Color.Black, light.colors!!.surface)
    }

    @Test
    fun `settings map onto the theme and blur is published`() {
        val (on, off) =
            seen(
                { DamailTheme(AppSettings(themeMode = ThemeMode.Dark, blur = true), content = it) },
                { DamailTheme(AppSettings(blur = false), content = it) },
            )
        assertTrue(on.dark!!)
        assertTrue(on.blur!!)
        assertFalse(off.blur!!)
    }
}
