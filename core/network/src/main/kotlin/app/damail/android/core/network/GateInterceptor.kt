package app.damail.android.core.network

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Network interceptor (runs once per hop, redirects included) that does two jobs for the access gate
 * in front of the server (docs/adr: access gate):
 *
 *  1. Adds the service token headers, but only to requests whose scheme, host and port are exactly the server's.
 *     A redirect to anywhere else never carries them, and any such header set by a caller is removed.
 *  2. Looks at what the server origin answered. A redirect to another host, a non-JSON 401/403, or an HTML page where
 *     the API should answer JSON is the gate talking, not DaMail: the call fails right there with [GateSignal]
 *     instead of following the redirect to the gate's sign-in page.
 */
internal class GateInterceptor(private val server: ServerUrlSource, private val gate: AccessGate) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val base = server.current()
        val hop = chain.request()
        val origin = hop.url.originKey()
        val exact = base != null && origin == base.originKey()
        val token = if (exact) gate.serviceToken()?.takeIf { it.origin == origin } else null
        val request =
            hop
                .newBuilder()
                .removeHeader(CLIENT_ID)
                .removeHeader(CLIENT_SECRET)
                .apply {
                    if (token != null) {
                        header(CLIENT_ID, token.clientId)
                        header(CLIENT_SECRET, token.clientSecret)
                    }
                }.build()
        val response = chain.proceed(request)
        if (base == null || !hop.url.host.equals(base.host, ignoreCase = true)) return response
        val info = GateDetector.inspect(response, base, sentToken = token != null) ?: return response
        response.close()
        gate.report(info)
        throw GateSignal(info)
    }

    companion object {
        const val CLIENT_ID = "CF-Access-Client-Id"
        const val CLIENT_SECRET = "CF-Access-Client-Secret"
    }
}

/**
 * Tells a gate's answer from DaMail's own. Pure: the interceptor feeds it each hop's [Response].
 *
 * Cloudflare Access answers an unauthenticated request with a 302 to `<team>.cloudflareaccess.com/cdn-cgi/access/login/...`
 * (or 401/403 when "401 response for service auth policies" or strict service tokens are on); Authelia, Authentik and
 * oauth2-proxy redirect (or answer 401/403 HTML) as well. DaMail itself always answers its API in JSON, errors included.
 */
internal object GateDetector {
    fun inspect(response: Response, server: HttpUrl, sentToken: Boolean): GateInfo? {
        val hop = response.request.url
        val reason = if (sentToken) GateReason.TokenRejected else GateReason.SignInRequired
        val cloudflare = response.header("cf-ray") != null || response.header("server").equals("cloudflare", ignoreCase = true)
        val type = response.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase()
        val json = type != null && (type == "application/json" || type.endsWith("+json"))
        val html = type == "text/html" || type == "application/xhtml+xml"

        fun info(host: String?) = GateInfo(reason, providerFor(cloudflare, host), host)

        return when {
            response.isRedirect -> {
                val target = response.header("Location")?.let { hop.resolve(it) }
                // Same host (http to https, trailing slash, sub-path): an ordinary redirect, OkHttp follows it.
                if (target == null || target.host.equals(hop.host, ignoreCase = true)) null else info(target.host)
            }

            (response.code == 401 || response.code == 403) && !json -> info(null)

            response.isSuccessful && html && expectsJson(hop, server) -> info(null)

            else -> null
        }
    }

    private fun providerFor(cloudflare: Boolean, host: String?): GateProvider = when {
        cloudflare || host?.endsWith(CLOUDFLARE_ACCESS_DOMAIN, ignoreCase = true) == true -> GateProvider.Cloudflare
        host != null -> GateProvider.Other
        else -> GateProvider.Unknown
    }

    /**
     * Everything under `/api/` answers JSON except attachment and raw-message downloads, which may be any type.
     * Left out as well:
     * - the sign-in probe (`/api/auth/status`): a site that answers it with HTML is simply not DaMail;
     * - the Web Push key (ADR 0026): it is only asked for right after the channel list came through the gate, and a
     *   server whose web page answers it does not have the route (its API changed), which means "no push", not a gate.
     */
    private fun expectsJson(url: HttpUrl, server: HttpUrl): Boolean {
        val path = url.encodedPath.removePrefix(server.encodedPath.trimEnd('/'))
        return path.startsWith("/api/") &&
            path != "/api/auth/status" &&
            path != WEB_PUSH_KEY_PATH &&
            !path.contains("/attachments/") &&
            !path.endsWith("/raw")
    }

    private const val WEB_PUSH_KEY_PATH = "/api/admin/channels/webpush/vapid"

    private const val CLOUDFLARE_ACCESS_DOMAIN = ".cloudflareaccess.com"
}
