package app.damail.android.feature.settings.language

import app.damail.android.core.network.DamailException
import app.damail.android.feature.settings.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException
import java.util.Locale

class FakeLanguage(var language: AppLanguage = AppLanguage.System, override val perApp: Boolean = true) : AppLanguageController {
    val applied = ArrayList<AppLanguage>()
    var device: Locale = Locale.US

    override fun current() = language

    override fun apply(language: AppLanguage) {
        applied += language
        this.language = language
    }

    override fun systemLocale() = device
}

@OptIn(ExperimentalCoroutinesApi::class)
class LanguageSettingTest {
    @get:Rule val main = MainDispatcherRule()

    private val platform = FakeLanguage()
    private val savedLocales = ArrayList<String>()
    private var saveFailure: Throwable? = null

    private fun TestScope.setting() = LanguageSetting(
        platform,
        {
            saveFailure?.let { throw it }
            savedLocales += it
        },
        this,
        main.dispatcher,
    )

    @Test
    fun `refresh reads the platform's language`() = runTest(main.dispatcher) {
        val setting = setting()
        platform.language = AppLanguage.ZhCn
        setting.refresh()
        advanceUntilIdle()
        assertEquals(AppLanguage.ZhCn, setting.current.value)
    }

    @Test
    fun `changing the language applies it locally and saves the resolved locale on the server`() = runTest(main.dispatcher) {
        val setting = setting()
        setting.choose(AppLanguage.ZhCn)
        assertEquals("shown at once, on both pages", AppLanguage.ZhCn, setting.current.value)
        advanceUntilIdle()
        assertEquals(listOf(AppLanguage.ZhCn), platform.applied)
        assertEquals(listOf("zh-CN"), savedLocales)

        platform.device = Locale.SIMPLIFIED_CHINESE
        setting.choose(AppLanguage.System)
        advanceUntilIdle()
        assertEquals(listOf("zh-CN", "zh-CN"), savedLocales)

        setting.choose(AppLanguage.En)
        advanceUntilIdle()
        assertEquals(listOf("zh-CN", "zh-CN", "en"), savedLocales)
    }

    @Test
    fun `choosing the current language does nothing`() = runTest(main.dispatcher) {
        val setting = setting()
        setting.choose(AppLanguage.System)
        advanceUntilIdle()
        assertTrue(platform.applied.isEmpty())
        assertTrue(savedLocales.isEmpty())
    }

    @Test
    fun `a failed server save is reported once but the app language stays changed`() = runTest(main.dispatcher) {
        saveFailure = DamailException.Network(IOException("offline"))
        val setting = setting()
        setting.choose(AppLanguage.En)
        advanceUntilIdle()
        assertTrue(setting.saveFailed.value)
        assertEquals(listOf(AppLanguage.En), platform.applied)
        assertEquals(AppLanguage.En, setting.current.value)
        assertTrue(setting.takeSaveFailed())
        assertFalse("two pages watch it, only one says it", setting.takeSaveFailed())
        assertFalse(setting.saveFailed.value)
    }
}
