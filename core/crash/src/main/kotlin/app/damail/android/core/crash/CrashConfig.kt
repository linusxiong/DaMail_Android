package app.damail.android.core.crash

import android.os.Build

/**
 * What the app tells this module about itself. [dsn] is the ingest address (an empty value disables
 * uploading; reports are still collected and can be shared by hand).
 */
data class CrashConfig(
    val versionName: String,
    val versionCode: Long,
    val debug: Boolean,
    val dsn: String,
    /** Sentry `release` prefix: stable across debug and release package names. */
    val appId: String = "app.damail.android",
) {
    val buildType: String get() = if (debug) "debug" else "release"

    /** `app.damail.android@0.1.0+1` */
    val release: String get() = "$appId@$versionName+$versionCode"
}

/** Build and device facts for a report. */
internal fun currentDevice(): DeviceInfo = DeviceInfo(
    manufacturer = Build.MANUFACTURER.orEmpty(),
    model = Build.MODEL.orEmpty(),
    abi = Build.SUPPORTED_ABIS?.firstOrNull().orEmpty(),
    release = Build.VERSION.RELEASE.orEmpty(),
    sdk = Build.VERSION.SDK_INT,
)
