package app.damail.android.feature.settings.notifications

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
        val saved = UnifiedPush.getSavedDistributor(context)
        val chosen =
            chooseDistributor(saved, own = context.packageName, builtIn = isInstalled(context.packageName)) {
                (UnifiedPush.resolveDefaultDistributor(context) as? ResolvedDistributor.Found)?.packageName
            }
        if (chosen != null && chosen != saved) UnifiedPush.saveDistributor(context, chosen)
        return chosen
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

/**
 * Which distributor to use. [builtIn]: the one inside the app works here, i.e. the phone has Google Play services.
 *
 * What the user chose stays, and so does an app that is the phone's only or default distributor. The exception is
 * gCompat-UP: it brings the same pushes over the same Play services connection, only through a second app that has to
 * be alive as well, so the built-in one takes its place.
 */
fun chooseDistributor(saved: String?, own: String, builtIn: Boolean, default: () -> String?): String? {
    if (!builtIn) return saved ?: default()
    return saved?.takeIf { it != PushDistributors.GCOMPAT_PACKAGE }
        ?: default()?.takeIf { it != PushDistributors.GCOMPAT_PACKAGE }
        ?: own
}

/** The distributors to choose from, the built-in one ([own]) first; gCompat-UP only where that one does not work. */
fun pushChoices(installed: List<String>, own: String): List<String> =
    if (own in installed) listOf(own) + installed.filter { it != own && it != PushDistributors.GCOMPAT_PACKAGE } else installed

/** What a tap on the push row does. */
sealed interface PushTap {
    /** Only the built-in distributor: there is nothing to choose, the row is not a button. */
    data object None : PushTap

    /** No distributor and no Google Play services: open the page to install one ([DISTRIBUTOR_INSTALL_LINKS]). */
    data object GetDistributor : PushTap

    /** One app and nothing else: [PushDistributors.linkIntent] right away. */
    data class Link(val distributor: String) : PushTap

    data class Choose(val distributors: List<String>) : PushTap
}

fun pushTap(choices: List<String>, own: String): PushTap = when {
    choices.isEmpty() -> PushTap.GetDistributor
    choices == listOf(own) -> PushTap.None
    choices.size == 1 -> PushTap.Link(choices.single())
    else -> PushTap.Choose(choices)
}

/** Where a phone without Google Play services gets a distributor: ntfy, the store app first, then the web page. */
val DISTRIBUTOR_INSTALL_LINKS =
    listOf(
        "market://details?id=${PushDistributors.NTFY_PACKAGE}",
        "https://play.google.com/store/apps/details?id=${PushDistributors.NTFY_PACKAGE}",
    )

/** The side of the connector the settings row needs. */
object PushDistributors {
    const val NTFY_PACKAGE = "io.heckel.ntfy"
    const val GCOMPAT_PACKAGE = "org.unifiedpush.distributor.fcm"

    /** Includes our own package when the built-in distributor works (the library looks for Google Play services). */
    fun choices(context: Context): List<String> = pushChoices(UnifiedPush.getDistributors(context), context.packageName)

    /**
     * Opens the link activity of [distributor]. It must not be skipped for a plain [PushControl.use]: an app that was installed and
     * never opened is in the stopped state and drops every broadcast, so the registration would never reach it.
     * Starting its activity is what brings it out of that state.
     */
    fun linkIntent(distributor: String): Intent = Intent(Intent.ACTION_VIEW, Uri.parse("unifiedpush://link")).setPackage(distributor)

    /** Opens the first of [DISTRIBUTOR_INSTALL_LINKS] something can open. */
    fun openInstallPage(context: Context) {
        for (link in DISTRIBUTOR_INSTALL_LINKS) {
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
