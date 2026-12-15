package app.damail.android.feature.settings.notifications

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import app.damail.android.core.model.ChannelPatch
import app.damail.android.core.model.WebPushChannelRequest
import app.damail.android.core.model.WebPushConfig
import app.damail.android.core.network.DamailException
import app.damail.android.core.network.api.ChannelsApi
import app.damail.android.core.network.apiCall
import org.unifiedpush.android.connector.UnifiedPush
import org.unifiedpush.android.connector.data.ResolvedDistributor

/** [PushConnector] on the UnifiedPush connector library; one registration (the library's default instance). */
class AndroidPushConnector(context: Context) : PushConnector {
    private val context: Context = context.applicationContext

    override fun distributor(): String? {
        UnifiedPush.getSavedDistributor(context)?.let { return it }
        return when (val resolved = UnifiedPush.resolveDefaultDistributor(context)) {
            is ResolvedDistributor.Found -> resolved.packageName.also { UnifiedPush.saveDistributor(context, it) }
            ResolvedDistributor.ToSelect, ResolvedDistributor.NoneAvailable -> null
        }
    }

    override fun saved(): String? = UnifiedPush.getSavedDistributor(context)

    override fun use(distributor: String) {
        UnifiedPush.saveDistributor(context, distributor)
    }

    override fun isInstalled(distributor: String): Boolean = distributor in UnifiedPush.getDistributors(context)

    override fun isStopped(distributor: String): Boolean = try {
        val packages = context.packageManager
        val info =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packages.getApplicationInfo(distributor, PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packages.getApplicationInfo(distributor, 0)
            }
        info.flags and ApplicationInfo.FLAG_STOPPED != 0
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    override fun register(vapidKey: String, description: String): Boolean = try {
        UnifiedPush.register(context, messageForDistributor = description, vapid = vapidKey)
        true
    } catch (_: UnifiedPush.VapidNotValidException) {
        false
    }

    override fun unregister() {
        UnifiedPush.unregister(context)
    }

    override fun isRegistered(): Boolean = UnifiedPush.getSavedDistributor(context) != null
}

/** What a tap on the push row does, from the distributors installed. */
sealed interface PushTap {
    /** None installed: open the page to install one ([distributorInstallLinks]). */
    data object GetDistributor : PushTap

    /**
     * One or several: the link flow ([PushDistributors.pick]), which opens the distributor's own link activity (the system
     * lets the user choose when there are several). Even for one distributor it must not be skipped for a plain "save it":
     * an app that was installed and never opened is in the stopped state and drops every broadcast, so the registration
     * would never reach it. Starting its activity is what brings it out of that state.
     */
    data object Pick : PushTap
}

fun pushTap(distributors: List<String>): PushTap = if (distributors.isEmpty()) PushTap.GetDistributor else PushTap.Pick

/**
 * Where a user without a distributor gets one, best first. With Google Play services: gCompat-UP, which delivers over
 * the Play services connection (no connection and no persistent notification of its own), from IzzyOnDroid. Without:
 * ntfy, the store app first and the web page when there is none.
 */
fun distributorInstallLinks(playServices: Boolean): List<String> = if (playServices) {
    listOf(PushDistributors.GCOMPAT_PAGE)
} else {
    listOf(
        "market://details?id=${PushDistributors.NTFY_PACKAGE}",
        "https://play.google.com/store/apps/details?id=${PushDistributors.NTFY_PACKAGE}",
    )
}

/** The picker side of the connector, for the settings row (it needs an Activity). */
object PushDistributors {
    const val NTFY_PACKAGE = "io.heckel.ntfy"
    const val GCOMPAT_PAGE = "https://apt.izzysoft.de/fdroid/index/apk/org.unifiedpush.distributor.fcm"
    const val PLAY_SERVICES_PACKAGE = "com.google.android.gms"

    fun installed(context: Context): List<String> = UnifiedPush.getDistributors(context)

    /** The link flow: starts the distributor's link activity; [done] gets true when one was chosen (it is saved already). */
    fun pick(activity: Activity, done: (Boolean) -> Unit) = UnifiedPush.tryPickDistributor(activity, done)

    /** Needs the `<queries>` entry for the package in this module's manifest. */
    fun hasPlayServices(context: Context): Boolean = try {
        val packages = context.packageManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packages.getPackageInfo(PLAY_SERVICES_PACKAGE, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packages.getPackageInfo(PLAY_SERVICES_PACKAGE, 0)
        }
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    /** Opens the page to install a distributor from ([distributorInstallLinks]): the first link something can open. */
    fun openInstallPage(context: Context) {
        for (link in distributorInstallLinks(hasPlayServices(context))) {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: ActivityNotFoundException) {
                // Try the next one.
            }
        }
    }
}

/** [ChannelGateway] on the admin API. */
class ApiChannelGateway(private val api: ChannelsApi) : ChannelGateway {
    override suspend fun probe(): ServerChannels {
        val listed =
            try {
                apiCall { api.list() }
            } catch (_: DamailException) {
                // No network, a gate, an error: nothing is known, so nothing is changed.
                return ServerChannels(ServerSupport.Unknown, null)
            }
        val ids = listed.items.map { it.id }.toSet()
        // `types` is the server's own list of channel types; only a server with Web Push has the VAPID route.
        if (WEBPUSH_TYPE !in listed.types) return ServerChannels(ServerSupport.Unsupported, ids)
        return ServerChannels(vapidSupport(), ids)
    }

    private suspend fun vapidSupport(): ServerSupport = try {
        ServerSupport.Supported(apiCall { api.vapid() }.publicKey)
    } catch (e: DamailException.Http) {
        if (e.status == 404) ServerSupport.Unsupported else ServerSupport.Unknown
    } catch (_: DamailException.Protocol) {
        // Something answered that is not a DaMail with Web Push (an HTML page, a proxy).
        ServerSupport.Unsupported
    } catch (_: DamailException) {
        ServerSupport.Unknown
    }

    override suspend fun create(name: String, config: WebPushConfig): Long =
        apiCall { api.create(WebPushChannelRequest(name, config, listOf(MAIL_EVENT))) }.id

    // Only the config is sent: events and enabled are what the user set in the web UI, and a PATCH would overwrite them.
    override suspend fun update(id: Long, config: WebPushConfig): Boolean = try {
        apiCall { api.update(id, ChannelPatch(config = config)) }
        true
    } catch (e: DamailException.Http) {
        if (e.status == 404) false else throw e
    }

    override suspend fun delete(id: Long) {
        apiCall { api.delete(id) }
    }

    companion object {
        /** New mail is what the app asks for; other events can be added to the channel in the web UI. */
        const val MAIL_EVENT = "message.received"

        /** The entry in the server's `types` list that says it can do Web Push. */
        const val WEBPUSH_TYPE = "webpush"
    }
}
