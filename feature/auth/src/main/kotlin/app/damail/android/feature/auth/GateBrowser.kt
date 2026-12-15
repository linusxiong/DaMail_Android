package app.damail.android.feature.auth

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import app.damail.android.core.network.originKey
import app.damail.android.core.ui.component.PageScaffold
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The access gate's own sign-in (Cloudflare Access: email PIN, Google, GitHub …; Authelia, Authentik …) in a
 * WebView. It opens [server]; whenever a page of the server origin has loaded, [verify] gets the cookies the system
 * cookie store holds for that origin and answers whether the gate lets us through now. Then [onDone].
 *
 * The WebView is for this one purpose: JavaScript on (identity providers need it), no file or content access,
 * only http(s) navigation, no new windows. Everything it stored (cookies, storage, cache) is wiped when it goes
 * away, except across a rotation, which keeps a half-finished sign-in. The cookies we need were copied by then.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun GateBrowser(server: HttpUrl, verify: suspend (cookieHeader: String?) -> Boolean, onDone: () -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var started by rememberSaveable { mutableStateOf(false) }
    val checking = remember { AtomicBoolean(false) }
    val finished = remember { AtomicBoolean(false) }
    val view = remember { WebView(context) }
    val origin = server.originKey()
    val currentVerify by rememberUpdatedState(verify)
    val currentDone by rememberUpdatedState(onDone)

    DisposableEffect(view) {
        if (!started) {
            wipeWebData(view)
            started = true
        }
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setGeolocationEnabled(false)
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            cacheMode = WebSettings.LOAD_NO_CACHE
        }
        view.webViewClient =
            object : WebViewClient() {
                // Stay in this WebView, http(s) only: no intent:, file:, mailto: or other app launches from a login page.
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    request.url.scheme !in WEB_SCHEMES

                override fun onPageFinished(view: WebView, url: String?) {
                    val here = url?.toHttpUrlOrNull()
                    // Only pages of the server origin say anything about the gate; the login pages are elsewhere.
                    if (here == null || here.originKey() != origin || finished.get() || !checking.compareAndSet(false, true)) return
                    val header = CookieManager.getInstance().getCookie(server.toString())
                    scope.launch {
                        try {
                            if (currentVerify(header) && finished.compareAndSet(false, true)) currentDone()
                        } finally {
                            checking.set(false)
                        }
                    }
                }
            }
        if (view.url == null) view.loadUrl(server.toString())
        onDispose {
            val rotating = (context as? android.app.Activity)?.isChangingConfigurations == true
            if (!rotating) wipeWebData(view)
            view.stopLoading()
            view.destroy()
        }
    }

    BackHandler { if (view.canGoBack()) view.goBack() else onCancel() }
    PageScaffold(title = server.host, onBack = onCancel, largeTitle = false, blurBar = false) { padding ->
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding())
    }
}

private val WEB_SCHEMES = setOf("http", "https")

/** Cookies, storage, cache, history and form data of the app's WebViews: nothing of the gate sign-in stays behind. */
private fun wipeWebData(view: WebView) {
    CookieManager.getInstance().removeAllCookies(null)
    CookieManager.getInstance().flush()
    WebStorage.getInstance().deleteAllData()
    view.clearCache(true)
    view.clearHistory()
    view.clearFormData()
}
