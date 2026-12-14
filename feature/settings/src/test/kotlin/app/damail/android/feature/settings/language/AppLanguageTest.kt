package app.damail.android.feature.settings.language

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class AppLanguageTest {
    @Test
    fun `platform locale tags map to a choice`() {
        assertEquals(AppLanguage.System, AppLanguage.fromTags(""))
        assertEquals(AppLanguage.System, AppLanguage.fromTags(null))
        assertEquals(AppLanguage.ZhCn, AppLanguage.fromTags("zh-CN"))
        assertEquals(AppLanguage.ZhCn, AppLanguage.fromTags("zh-Hans-CN,en"))
        assertEquals(AppLanguage.En, AppLanguage.fromTags("en"))
        assertEquals(AppLanguage.En, AppLanguage.fromTags("en-US"))
        assertEquals(AppLanguage.System, AppLanguage.fromTags("fr-FR"))
    }

    @Test
    fun `the server only knows zh-CN and en`() {
        assertEquals("zh-CN", serverLocaleFor(Locale.forLanguageTag("zh-TW")))
        assertEquals("zh-CN", serverLocaleFor(Locale.SIMPLIFIED_CHINESE))
        assertEquals("en", serverLocaleFor(Locale.US))
        assertEquals("en", serverLocaleFor(Locale.FRANCE))
    }

    @Test
    fun `an explicit choice wins over the device language, system follows it`() {
        assertEquals("zh-CN", AppLanguage.ZhCn.serverLocale(Locale.US))
        assertEquals("en", AppLanguage.En.serverLocale(Locale.SIMPLIFIED_CHINESE))
        assertEquals("zh-CN", AppLanguage.System.serverLocale(Locale.SIMPLIFIED_CHINESE))
        assertEquals("en", AppLanguage.System.serverLocale(Locale.GERMANY))
    }

    @Test
    fun `tags are what the platform expects`() {
        assertEquals("", AppLanguage.System.tag)
        assertEquals("zh-CN", AppLanguage.ZhCn.tag)
        assertEquals("en", AppLanguage.En.tag)
    }
}
