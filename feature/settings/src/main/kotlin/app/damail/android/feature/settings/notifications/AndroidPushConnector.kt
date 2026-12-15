package app.damail.android.feature.settings.notifications

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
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
    /** None installed: offer ntfy in the store. */
    data object GetDistributor : PushTap

    /** Exactly one: use it. */
    data class Use(val packageName: String) : PushTap

    /** Several: the system picker. */
    data object Pick : PushTap
}

fun pushTap(distributors: List<String>): PushTap = when (distributors.size) {
    0 -> PushTap.GetDistributor
    1 -> PushTap.Use(distributors.single())
    else -> PushTap.Pick
}

/** The picker side of the connector, for the settings row (it needs an Activity). */
object PushDistributors {
    const val NTFY_PACKAGE = "io.heckel.ntfy"

    fun installed(context: Context): List<String> = UnifiedPush.getDistributors(context)

    fun use(context: Context, packageName: String) = UnifiedPush.saveDistributor(context, packageName)

    /** The system chooser; [done] gets true when the user picked one (it is saved already). */
    fun pick(activity: Activity, done: (Boolean) -> Unit) = UnifiedPush.tryPickDistributor(activity, done)

    /** Opens ntfy in the store: the market app first, the web page when no store app is there. */
    fun openStore(context: Context) {
        val market = Uri.parse("market://details?id=$NTFY_PACKAGE")
        val web = Uri.parse("https://play.google.com/store/apps/details?id=$NTFY_PACKAGE")
        for (uri in listOf(market, web)) {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: ActivityNotFoundException) {
                // Try the next one.
            }
        }
    }
}

/** [ChannelGateway] on the admin API. */
class ApiChannelGateway(private val api: ChannelsApi) : ChannelGateway {
    override suspend fun support(): ServerSupport = try {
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

    override suspend fun exists(id: Long): Boolean? = try {
        apiCall { api.list() }.items.any { it.id == id }
    } catch (_: DamailException) {
        null
    }

    override suspend fun delete(id: Long) {
        apiCall { api.delete(id) }
    }

    companion object {
        /** New mail is what the app asks for; other events can be added to the channel in the web UI. */
        const val MAIL_EVENT = "message.received"
    }
}
