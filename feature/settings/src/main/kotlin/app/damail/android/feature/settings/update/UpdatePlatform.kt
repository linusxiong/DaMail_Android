package app.damail.android.feature.settings.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.IntentCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** What the updater needs from the system; [AndroidUpdatePlatform] in the app, a fake in tests. */
interface UpdatePlatform {
    fun installedVersionCode(): Long

    /** The installed app is signed with the certificate whose SHA-256 is [sha256Hex]. */
    fun signedWith(sha256Hex: String): Boolean

    /**
     * Another app keeps this one up to date: an F-Droid client, Obtainium or any other non-system installer.
     * Sideloads (the system package installer, adb) and our own updates are not.
     */
    fun installedByUpdaterApp(): Boolean

    /** The file is this app, at [versionCode], signed with the [signerSha256] certificate. */
    fun verify(file: File, versionCode: Long, signerSha256: String): Boolean

    /** Hands the APK to the system installer; the result arrives through [UpdateInstallReceiver]. */
    suspend fun install(file: File)
}

/** How a PackageInstaller session ended, as far as the updater cares. */
enum class InstallResult { UserAction, Success, Aborted, Failed }

/** Lets [UpdateInstallReceiver] reach the running updater (set when it is created). */
internal object UpdateRuntime {
    @Volatile var onResult: ((InstallResult) -> Unit)? = null
}

class AndroidUpdatePlatform(context: Context) : UpdatePlatform {
    private val context = context.applicationContext
    private val pm = this.context.packageManager
    private val packageName = this.context.packageName

    override fun installedVersionCode(): Long = packageInfo(0).longVersionCode

    override fun signedWith(sha256Hex: String): Boolean {
        val cert = sha256Hex.hexToBytesOrNull() ?: return false
        return pm.hasSigningCertificate(packageName, cert, PackageManager.CERT_INPUT_SHA256)
    }

    override fun installedByUpdaterApp(): Boolean {
        val installer =
            try {
                pm.getInstallSourceInfo(packageName).installingPackageName
            } catch (_: PackageManager.NameNotFoundException) {
                null
            } ?: return false
        if (installer == packageName) return false
        // The app that installed this one is always visible to it (package visibility rules).
        return try {
            pm.getApplicationInfo(installer, 0).flags and ApplicationInfo.FLAG_SYSTEM == 0
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    override fun verify(file: File, versionCode: Long, signerSha256: String): Boolean {
        val info = archiveInfo(file) ?: return false
        if (info.packageName != packageName || info.longVersionCode != versionCode) return false
        // No signing info means the platform could not read it here; the installer still refuses a different signer.
        val signing = info.signingInfo ?: return true
        val certs = if (signing.hasMultipleSigners()) signing.apkContentsSigners else signing.signingCertificateHistory
        val expected = signerSha256.lowercase()
        val digests = certs.orEmpty().map { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).toHex() }
        return if (signing.hasMultipleSigners()) digests.all { it == expected } else expected in digests
    }

    override suspend fun install(file: File) = withContext(Dispatchers.IO) {
        val installer = pm.packageInstaller
        // One update at a time: a session left over from an earlier try would only confuse the result.
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val params =
            PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(packageName)
                setSize(file.length())
                setInstallReason(PackageManager.INSTALL_REASON_USER)
            }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                file.inputStream().use { input ->
                    session.openWrite("base.apk", 0, file.length()).use { output ->
                        input.copyTo(output)
                        session.fsync(output)
                    }
                }
                // Mutable because the system adds the status extras; explicit, so nothing else can receive it.
                val callback = Intent(context, UpdateInstallReceiver::class.java).setPackage(packageName)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                session.commit(PendingIntent.getBroadcast(context, id, callback, flags).intentSender)
            }
        } catch (e: IOException) {
            installer.abandonSession(id)
            throw e
        } catch (e: SecurityException) {
            installer.abandonSession(id)
            throw IOException(e)
        }
    }

    private fun packageInfo(flags: Int): PackageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
    } else {
        @Suppress("DEPRECATION")
        pm.getPackageInfo(packageName, flags)
    }

    private fun archiveInfo(file: File): PackageInfo? {
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(file.path, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(file.path, flags)
        }
    }
}

/**
 * The installer session's status (not exported: only the system, through our own explicit PendingIntent, sends it).
 * When the system wants the user to confirm, it hands us its confirmation screen to start.
 */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result =
            when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                    if (confirm != null && isSystemConfirmation(context, confirm)) {
                        context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        InstallResult.UserAction
                    } else {
                        InstallResult.Failed
                    }
                }

                PackageInstaller.STATUS_SUCCESS -> InstallResult.Success

                PackageInstaller.STATUS_FAILURE_ABORTED -> InstallResult.Aborted

                else -> {
                    Log.w(TAG, "install failed: ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                    InstallResult.Failed
                }
            }
        UpdateRuntime.onResult?.invoke(result)
    }

    /**
     * Defense in depth against intent redirection (android/skills intent-security): the nested intent must not
     * point into this app and must not carry URI grants. Only the system can reach this receiver anyway.
     */
    private fun isSystemConfirmation(context: Context, confirm: Intent): Boolean {
        val own = context.packageName
        val grants =
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
        return confirm.component?.packageName != own &&
            confirm.`package` != own &&
            confirm.selector == null &&
            confirm.flags and grants == 0
    }

    private companion object {
        const val TAG = "DamailUpdate"
    }
}

private fun String.hexToBytesOrNull(): ByteArray? {
    if (length % 2 != 0 || any { Character.digit(it, HEX) < 0 }) return null
    return ByteArray(length / 2) { i -> substring(i * 2, i * 2 + 2).toInt(HEX).toByte() }
}

private const val HEX = 16
