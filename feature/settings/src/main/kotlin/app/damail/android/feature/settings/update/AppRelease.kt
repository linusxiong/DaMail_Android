package app.damail.android.feature.settings.update

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Locale

/** A newer build of this app, as the update index describes it (ADR 0027). */
@Serializable
data class AppRelease(
    val versionName: String,
    val versionCode: Long,
    val apkUrl: String,
    val size: Long,
    /** Lowercase hex SHA-256 of the APK file. */
    val sha256: String,
    /** "What's new" by locale tag (`en-US`, `zh-CN`), plain text from the fastlane changelogs. */
    val whatsNew: Map<String, String> = emptyMap(),
) {
    /** The notes for [locale]: same tag, then same language, then English, then whatever there is. */
    fun notes(locale: Locale): String {
        val tag = locale.toLanguageTag()
        val text =
            whatsNew[tag]
                ?: whatsNew.entries.firstOrNull { Locale.forLanguageTag(it.key).language == locale.language }?.value
                ?: whatsNew["en-US"]
                ?: whatsNew.values.firstOrNull()
        return text.orEmpty().trim()
    }
}

/**
 * Reads the self-hosted F-Droid repository's `index-v2.json` (the same file F-Droid clients read) and picks the newest
 * version of this app that this device can install and that our release key signed. Anything malformed or unexpected is
 * skipped instead of trusted: the APK's own signature is checked again after download, and Android checks it once more.
 */
object UpdateIndex {
    /** The index of a single-app repository is a few KB; anything far larger is not ours. */
    const val MAX_BYTES = 1L shl 20

    private val json = Json { ignoreUnknownKeys = true }

    /** Plain file names only: no directories, no `..`, nothing that could resolve outside the repository folder. */
    private val fileName = Regex("[A-Za-z0-9._-]+\\.apk")
    private val hex64 = Regex("[0-9a-f]{64}")

    fun parse(body: String, indexUrl: String, packageName: String, signerSha256: String, sdkInt: Int): AppRelease? {
        val index = json.decodeFromString(IndexV2.serializer(), body)
        val versions = index.packages[packageName]?.versions?.values ?: return null
        val base = indexUrl.toHttpUrlOrNull() ?: return null
        val signer = signerSha256.lowercase()
        return versions
            .asSequence()
            .filter { (it.manifest.usesSdk?.minSdkVersion ?: 1) <= sdkInt }
            .filter { signer in it.manifest.signer?.sha256.orEmpty().map(String::lowercase) }
            .filter { hex64.matches(it.file.sha256.lowercase()) && it.file.size > 0 }
            .mapNotNull { version ->
                val name = version.file.name.removePrefix("/")
                if (!fileName.matches(name)) return@mapNotNull null
                // Same scheme, host and port as the index: the repository serves its own files.
                val url = base.resolve(name)?.takeIf { it.scheme == base.scheme && it.host == base.host && it.port == base.port }
                url?.let {
                    AppRelease(
                        versionName = version.manifest.versionName,
                        versionCode = version.manifest.versionCode,
                        apkUrl = it.toString(),
                        size = version.file.size,
                        sha256 = version.file.sha256.lowercase(),
                        whatsNew = version.whatsNew,
                    )
                }
            }.maxByOrNull { it.versionCode }
    }

    @Serializable
    private class IndexV2(val packages: Map<String, Package> = emptyMap())

    @Serializable
    private class Package(val versions: Map<String, Version> = emptyMap())

    @Serializable
    private class Version(val file: FileEntry, val manifest: Manifest, val whatsNew: Map<String, String> = emptyMap())

    @Serializable
    private class FileEntry(val name: String, val sha256: String, val size: Long)

    @Serializable
    private class Manifest(val versionName: String, val versionCode: Long, val usesSdk: UsesSdk? = null, val signer: Signer? = null)

    @Serializable
    private class UsesSdk(val minSdkVersion: Int = 1)

    @Serializable
    private class Signer(val sha256: List<String> = emptyList())
}
