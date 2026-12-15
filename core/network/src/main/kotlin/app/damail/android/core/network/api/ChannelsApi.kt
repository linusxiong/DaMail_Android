package app.damail.android.core.network.api

import app.damail.android.core.model.ChannelList
import app.damail.android.core.model.ChannelPatch
import app.damail.android.core.model.NotifyChannel
import app.damail.android.core.model.VapidKey
import app.damail.android.core.model.WebPushChannelRequest
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path

/**
 * The `webpush` notification channel (UnifiedPush, ADR 0026). Session cookie only, like the rest of `/api/admin`.
 * Whether the server has the feature is read from [list] (`types` contains `webpush`). Never probe [vapid] to find out:
 * a server without the route does not answer 404 but with its web page (200 HTML), which looks like an access gate.
 */
interface ChannelsApi {
    /** The server's VAPID public key; the first call creates the key pair. Only call it when [list] shows `webpush`. */
    @GET("api/admin/channels/webpush/vapid")
    suspend fun vapid(): VapidKey

    /** `{items, events, types}`: the app reads `types` (does the server do Web Push?) and checks its own id is among `items`. */
    @GET("api/admin/channels")
    suspend fun list(): ChannelList

    @POST("api/admin/channels")
    suspend fun create(@Body body: WebPushChannelRequest): NotifyChannel

    /** 404 when the channel is gone (the server deletes one itself when its endpoint answers 404 or 410). */
    @PATCH("api/admin/channels/{id}")
    suspend fun update(@Path("id") id: Long, @Body body: ChannelPatch): NotifyChannel

    /** Answers 200 `{"ok":true}` also for an id that no longer exists. */
    @DELETE("api/admin/channels/{id}")
    suspend fun delete(@Path("id") id: Long)
}
