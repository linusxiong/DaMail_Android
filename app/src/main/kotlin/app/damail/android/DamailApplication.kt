package app.damail.android

import android.app.Application
import android.os.StrictMode
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import app.damail.android.core.data.AppGraph
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class DamailApplication :
    Application(),
    SingletonImageLoader.Factory {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder().detectAll().penaltyLog().build())
            StrictMode.setVmPolicy(StrictMode.VmPolicy.Builder().detectAll().penaltyLog().build())
        }
        graph = AppGraph(this, isDebug = BuildConfig.DEBUG, versionName = BuildConfig.VERSION_NAME)

        // SSE only while visible (ADR 0007).
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) = graph.liveEvents.setForeground(true)

                override fun onStop(owner: LifecycleOwner) = graph.liveEvents.setForeground(false)
            },
        )
        graph.appScope.launch { graph.cache.trim(TimeUnit.DAYS.toMillis(30)) }
    }

    /** Images (sender icons, inline attachments) go through the authenticated client. */
    override fun newImageLoader(context: android.content.Context): ImageLoader = ImageLoader
        .Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { graph.network.client })) }
        .build()
}
