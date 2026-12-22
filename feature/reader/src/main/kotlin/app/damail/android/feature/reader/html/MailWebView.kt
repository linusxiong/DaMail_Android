package app.damail.android.feature.reader.html

import android.annotation.SuppressLint
import android.content.Context
import android.view.ContextThemeWrapper
import android.view.View
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.util.trace
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import app.damail.android.core.ui.LocalAppGraph
import okhttp3.OkHttpClient
import okhttp3.Request
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.ByteArrayInputStream
import java.io.IOException
import kotlin.math.roundToInt
import android.graphics.Color as AndroidColor

/**
 * Renders one message's prepared HTML (docs/spec/security.md). JavaScript, file and content access
 * are off; the client below decides every navigation and every sub-resource. The view is exactly as
 * tall as its document ([ContentWebView]), so the page scrolls as a whole instead of nesting a second
 * scroller. One instance exists per expanded message and is destroyed when the message collapses or
 * the screen closes; it never lives in a recycled lazy item. [onLoaded]: the whole document, pictures included, is there.
 */
@Composable
internal fun MailWebView(
    document: String,
    messageId: Long,
    policy: ResourcePolicy,
    inlineTypes: Map<Int, String>,
    onLink: (String) -> Unit,
    onLoaded: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val graph = LocalAppGraph.current
    val dark = MiuixTheme.colorScheme.surface.luminance() < DARK_LUMINANCE
    val fontScale = LocalDensity.current.fontScale
    val client = remember(graph) { MailWebClient(graph.network.client) }
    // A WebView whose renderer died is unusable: bumping this builds a fresh one.
    var generation by remember { mutableIntStateOf(0) }
    client.onRendererGone = { generation++ }
    // The WebView's notion of dark follows the app theme, which is fixed at creation.
    key(dark, generation) {
        AndroidView(
            factory = { context -> trace("MailWebView.create") { createMailWebView(context, dark, client) } },
            update = { view ->
                client.messageId = messageId
                client.policy = policy
                client.inlineTypes = inlineTypes
                client.onLink = onLink
                client.onLoaded = onLoaded
                view.settings.textZoom = (fontScale * PERCENT).roundToInt()
                if (view.tag !== document) {
                    view.tag = document
                    // No address (about:blank), never an http(s) one: Chromium holds the first frame of such a page back until
                    // something is painted, 500 ms at most, and a view without a height paints nothing. The height only comes
                    // with that frame, so every mail would stand empty for half a second (docs/mistakes.md).
                    trace("MailWebView.load") { view.loadDataWithBaseURL(null, document, "text/html", "utf-8", null) }
                }
            },
            onRelease = { view ->
                view.stopLoading()
                view.destroy()
            },
            modifier = modifier.clipToBounds(),
        )
    }
}

private const val DARK_LUMINANCE = 0.5f
private const val PERCENT = 100

@SuppressLint("SetJavaScriptEnabled")
@Suppress("DEPRECATION")
private fun createMailWebView(context: Context, dark: Boolean, client: MailWebClient): WebView {
    val themed = ContextThemeWrapper(context, if (dark) android.R.style.Theme_Material else android.R.style.Theme_Material_Light)
    return ContentWebView(themed).apply {
        webViewClient = client
        setBackgroundColor(AndroidColor.TRANSPARENT)
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        with(settings) {
            javaScriptEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            domStorageEnabled = false
            setGeolocationEnabled(false)
            saveFormData = false
            savePassword = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            // Lay out at the screen width and shrink wide newsletter tables to fit; pinch to zoom stays available.
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            try {
                WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, dark)
            } catch (_: UnsupportedOperationException) {
                // The WebView provider changed between the check and the call; the mail simply stays light.
            }
        }
    }
}

/**
 * The only door out of the document. Links are reported (never followed by the WebView); resources
 * are answered by [ResourcePolicy]. Fields are written on the main thread and read on WebView's
 * network threads, hence volatile.
 */
internal class MailWebClient(private val http: OkHttpClient) : WebViewClient() {
    @Volatile var messageId: Long = 0

    @Volatile var policy: ResourcePolicy = ResourcePolicy(0, emptySet(), allowRemote = false)

    @Volatile var inlineTypes: Map<Int, String> = emptyMap()

    @Volatile var onLink: (String) -> Unit = {}

    var onLoaded: () -> Unit = {}

    var onRendererGone: () -> Unit = {}

    override fun onPageFinished(view: WebView, url: String?) = onLoaded()

    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        onRendererGone()
        return true
    }

    /** Zooming changes the document's height in pixels; [ContentWebView] resizes on the next draw, this is just sooner. */
    override fun onScaleChanged(view: WebView, oldScale: Float, newScale: Float) {
        view.requestLayout()
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        if (request.isForMainFrame) onLink(request.url.toString())
        return true
    }

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        if (request.isForMainFrame) return null
        return when (val decision = policy.decide(request.url.toString())) {
            ResourceDecision.Allow -> null
            ResourceDecision.Block -> blocked()
            is ResourceDecision.ServeInline -> inlineImage(decision.index)
        }
    }

    /** Fetches the message's own attachment through the signed-in client; this runs on a WebView IO thread. */
    private fun inlineImage(index: Int): WebResourceResponse {
        val id = messageId
        val declared = inlineTypes[index]
        return try {
            val response = http.newCall(Request.Builder().url(HtmlPreparer.inlineUrl(id, index)).build()).execute()
            val type = if (response.isSuccessful) inlineImageType(response.header("Content-Type"), declared) else null
            if (type == null) {
                response.close()
                blocked()
            } else {
                WebResourceResponse(type, null, OK, "OK", emptyMap(), response.body.byteStream())
            }
        } catch (_: IOException) {
            blocked()
        }
    }

    private fun blocked() = WebResourceResponse("text/plain", "utf-8", FORBIDDEN, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))

    private companion object {
        const val OK = 200
        const val FORBIDDEN = 403
    }
}
