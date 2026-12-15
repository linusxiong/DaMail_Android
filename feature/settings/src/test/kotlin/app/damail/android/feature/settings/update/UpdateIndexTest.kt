package app.damail.android.feature.settings.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

internal const val PKG = "app.damail.android"
internal const val SIGNER = "564338bd3eab48c2594cde9865ae496848b39c093d06044dd04954e30e603004"
internal const val OTHER_SIGNER = "0000000000000000000000000000000000000000000000000000000000000000"
internal const val INDEX_URL = "https://repo.example.com/DaMail_Android/repo/index-v2.json"

/** One entry of `packages.<pkg>.versions` in the shape fdroidserver writes (index v2). */
internal fun versionJson(
    code: Long,
    name: String = "1.${code / 100 % 100}.${code % 100}",
    file: String = "/${PKG}_$code.apk",
    sha256: String = "a".repeat(64),
    size: Long = 1234,
    signer: String = SIGNER,
    minSdk: Int = 31,
    whatsNew: String = """{"en-US":"English notes\n","zh-CN":"中文说明\n"}""",
): String =
    """
    "${code}key": {
      "added": 1797367488000,
      "file": {"name": "$file", "sha256": "$sha256", "size": $size},
      "manifest": {
        "versionName": "$name", "versionCode": $code,
        "usesSdk": {"minSdkVersion": $minSdk, "targetSdkVersion": 37},
        "signer": {"sha256": ["$signer"]},
        "nativecode": ["arm64-v8a"]
      },
      "whatsNew": $whatsNew
    }
    """.trimIndent()

internal fun indexJson(vararg versions: String, pkg: String = PKG): String =
    """
    {
      "repo": {"name": {"en-US": "DaMail"}, "address": "https://repo.example.com/DaMail_Android/repo", "timestamp": 1},
      "packages": {"$pkg": {"metadata": {"name": {"en-US": "DaMail"}}, "versions": {${versions.joinToString(",")}}}}
    }
    """.trimIndent()

class UpdateIndexTest {
    private fun parse(body: String, sdk: Int = 36) = UpdateIndex.parse(body, INDEX_URL, PKG, SIGNER, sdk)

    @Test
    fun `picks the newest version and resolves its file next to the index`() {
        val release = parse(indexJson(versionJson(10100), versionJson(10200, sha256 = "B".repeat(64), size = 6366317)))!!
        assertEquals(10200L, release.versionCode)
        assertEquals("1.2.0", release.versionName)
        assertEquals("https://repo.example.com/DaMail_Android/repo/${PKG}_10200.apk", release.apkUrl)
        assertEquals(6366317L, release.size)
        assertEquals("b".repeat(64), release.sha256)
    }

    @Test
    fun `skips versions signed by another key or needing a newer Android`() {
        val release = parse(indexJson(versionJson(10100), versionJson(10300, signer = OTHER_SIGNER), versionJson(10200, minSdk = 40)))
        assertEquals(10100L, release?.versionCode)
    }

    @Test
    fun `file names that could leave the repository folder are skipped`() {
        assertNull(parse(indexJson(versionJson(10200, file = "/../evil.apk"))))
        assertNull(parse(indexJson(versionJson(10200, file = "/sub/dir.apk"))))
        assertNull(parse(indexJson(versionJson(10200, file = "//evil.example.com/x.apk"))))
        assertNull(parse(indexJson(versionJson(10200, file = "/x.apk?y=1"))))
    }

    @Test
    fun `bad hashes and sizes are skipped, other packages ignored`() {
        assertNull(parse(indexJson(versionJson(10200, sha256 = "abc"))))
        assertNull(parse(indexJson(versionJson(10200, size = 0))))
        assertNull(parse(indexJson(versionJson(10200), pkg = "org.example.other")))
        assertNull(parse("""{"packages":{}}"""))
    }

    @Test
    fun `notes follow the locale, then English`() {
        val release = parse(indexJson(versionJson(10200)))!!
        assertEquals("中文说明", release.notes(Locale.SIMPLIFIED_CHINESE))
        assertEquals("中文说明", release.notes(Locale.forLanguageTag("zh-Hans-CN")))
        assertEquals("English notes", release.notes(Locale.US))
        assertEquals("English notes", release.notes(Locale.GERMANY))
        val none = parse(indexJson(versionJson(10200, whatsNew = "{}")))!!
        assertEquals("", none.notes(Locale.US))
    }
}
