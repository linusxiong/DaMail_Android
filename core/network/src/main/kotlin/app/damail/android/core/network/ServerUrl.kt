package app.damail.android.core.network

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Placeholder base URL for Retrofit; [BaseUrlInterceptor] swaps in the signed-in instance. */
internal const val PLACEHOLDER_BASE_URL = "http://damail.invalid/"

/** Provides the URL of the DaMail instance the app is currently talking to. */
fun interface ServerUrlSource {
    fun current(): HttpUrl?
}

object ServerUrls {
    /**
     * Normalizes what a user types into a base URL: adds https:// when no scheme is given,
     * drops query/fragment, and keeps an optional path prefix (reverse proxies under a sub-path).
     * Returns null when it is not a usable http(s) URL.
     */
    fun normalize(input: String): HttpUrl? {
        val trimmed = input.trim().trimEnd('/')
        if (trimmed.isEmpty()) return null
        val withScheme = if ("://" in trimmed) trimmed else "https://$trimmed"
        val url = withScheme.toHttpUrlOrNull() ?: return null
        if (url.host.isEmpty()) return null
        val segments = url.pathSegments.filter { it.isNotEmpty() }
        return url
            .newBuilder()
            .query(null)
            .fragment(null)
            .encodedPath("/")
            .apply { segments.forEach { addPathSegment(it) } }
            .build()
    }

    /** Resolves an absolute server path such as `/api/v1/messages/1/attachments/0` against [base]. */
    fun resolve(base: HttpUrl, absolutePath: String): HttpUrl {
        val prefix = base.encodedPath.trimEnd('/')
        return base
            .newBuilder()
            .encodedPath(prefix + absolutePath)
            .build()
    }
}
