package app.damail.android.feature.settings.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Where this build looks for updates. Empty values switch the in-app updater off (official F-Droid builds, forks). */
data class UpdateConfig(
    /** `index-v2.json` of the self-hosted F-Droid repository. */
    val indexUrl: String,
    /** SHA-256 of the release signing certificate, lowercase hex. */
    val signerSha256: String,
) {
    val configured: Boolean get() = indexUrl.isNotEmpty() && signerSha256.isNotEmpty()

    companion object {
        val Off = UpdateConfig(indexUrl = "", signerSha256 = "")
    }
}

/** The newest release in the update index, or null when it lists none for this app. */
fun interface ReleaseSource {
    suspend fun latest(): AppRelease?
}

/** Fetches a release's APK into a local file whose size and SHA-256 match the index. */
fun interface ApkDownloader {
    /** [onProgress] gets 0..1. Throws [IOException] on network errors, [UpdateFileException] when the file does not match. */
    suspend fun download(release: AppRelease, onProgress: (Float) -> Unit): File
}

/** The downloaded file is not what the index announced (size, hash, package, version or signer). */
class UpdateFileException(message: String) : IOException(message)

/**
 * HTTP for the updater. A client of its own: no session cookies, no service-token headers and no instance URL
 * rewriting, since none of that belongs on requests to the update repository.
 */
class UpdateNetwork(
    private val config: UpdateConfig,
    private val packageName: String,
    private val sdkInt: Int,
    private val userAgent: String,
    /** Private cache folder for the APK; holds one file at a time. */
    private val dir: File,
    private val client: OkHttpClient = defaultClient(),
) : ReleaseSource,
    ApkDownloader {
    override suspend fun latest(): AppRelease? = withContext(Dispatchers.IO) {
        val request =
            Request
                .Builder()
                .url(config.indexUrl)
                .header("User-Agent", userAgent)
                .header("Cache-Control", "no-cache")
                .build()
        client.newCall(request).execute().use { response ->
            if (response.code == HTTP_NOT_FOUND) return@withContext null
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body
            if (body.contentLength() > UpdateIndex.MAX_BYTES) throw IOException("index too large")
            val bytes = body.source().apply { request(UpdateIndex.MAX_BYTES + 1) }.buffer
            if (bytes.size > UpdateIndex.MAX_BYTES) throw IOException("index too large")
            val text = bytes.readUtf8()
            try {
                UpdateIndex.parse(text, config.indexUrl, packageName, config.signerSha256, sdkInt)
            } catch (e: kotlinx.serialization.SerializationException) {
                throw IOException("unreadable index", e)
            } catch (e: IllegalArgumentException) {
                throw IOException("unreadable index", e)
            }
        }
    }

    override suspend fun download(release: AppRelease, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val target = File(dir, "${release.versionCode}.apk")
        if (target.isFile && target.length() == release.size && sha256(target) == release.sha256) {
            onProgress(1f)
            return@withContext target
        }
        dir.listFiles()?.forEach { it.delete() }
        val part = File(dir, "${release.versionCode}.apk.part")
        val request =
            Request
                .Builder()
                .url(release.apkUrl)
                .header("User-Agent", userAgent)
                .build()
        val call = client.newCall(request)
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                val digest = MessageDigest.getInstance("SHA-256")
                var written = 0L
                var reported = -1
                response.body.byteStream().use { input ->
                    part.outputStream().use { output ->
                        val buffer = ByteArray(BUFFER)
                        while (true) {
                            ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            written += n
                            if (written > release.size) throw UpdateFileException("larger than announced")
                            output.write(buffer, 0, n)
                            digest.update(buffer, 0, n)
                            val percent = (written * PERCENT / release.size).toInt()
                            if (percent != reported) {
                                reported = percent
                                onProgress(percent / PERCENT.toFloat())
                            }
                        }
                    }
                }
                if (written != release.size) throw UpdateFileException("size $written, expected ${release.size}")
                if (digest.digest().toHex() != release.sha256) throw UpdateFileException("hash mismatch")
            }
            if (!part.renameTo(target)) throw IOException("cannot keep the download")
            target
        } catch (e: Throwable) {
            call.cancel()
            part.delete()
            throw e
        }
    }

    /** Deletes downloads of versions that are already installed (or older). */
    fun clean(installedVersionCode: Long) {
        dir.listFiles()?.forEach { file ->
            val code = file.name.substringBefore('.').toLongOrNull()
            if (code == null || code <= installedVersionCode || file.name.endsWith(".part")) file.delete()
        }
    }

    private companion object {
        const val HTTP_NOT_FOUND = 404
        const val BUFFER = 64 * 1024
        const val PERCENT = 100L

        fun defaultClient(): OkHttpClient = OkHttpClient
            .Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}

internal fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
    }
    return digest.digest().toHex()
}

internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
