package app.damail.android.feature.settings.update

import android.os.Build
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import app.damail.android.core.data.AppGraph
import java.io.File

/**
 * The app's updater. `DamailApplication` registers this build's [UpdateConfig] first; without one (tests, previews)
 * the updater stays off.
 */
fun AppGraph.appUpdater(): AppUpdater = singleton { graph ->
    val config = graph.singleton(UpdateConfig::class) { UpdateConfig.Off }
    val network =
        UpdateNetwork(
            config = config,
            packageName = graph.context.packageName,
            sdkInt = Build.VERSION.SDK_INT,
            userAgent = "DaMail-Android/${graph.versionName}",
            dir = File(graph.context.cacheDir, "updates"),
        )
    AppUpdater(
        config = config,
        platform = AndroidUpdatePlatform(graph.context),
        source = network,
        downloader = network,
        prefs = UpdateStore(PreferenceDataStoreFactory.create { graph.context.preferencesDataStoreFile("updates") }),
        scope = graph.appScope,
        cleanDownloads = network::clean,
    )
}
