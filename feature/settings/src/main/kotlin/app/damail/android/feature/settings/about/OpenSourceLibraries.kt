package app.damail.android.feature.settings.about

/**
 * The libraries that ship in the app, as listed in `gradle/libs.versions.toml` (ADR 0003). [groups]
 * are the Maven groups an entry covers; a unit test fails when the catalog gets a group that no
 * entry mentions, so this list cannot silently go stale. Versions are left out on purpose.
 */
internal data class OpenSourceLibrary(val name: String, val license: String, val url: String, val groups: List<String>)

private const val APACHE = "APACHE-2.0"

internal val OpenSourceLibraries =
    listOf(
        OpenSourceLibrary("miuix", APACHE, "https://github.com/compose-miuix-ui/miuix", listOf("top.yukonga.miuix.kmp")),
        OpenSourceLibrary(
            "Jetpack Compose",
            APACHE,
            "https://developer.android.com/jetpack/compose",
            listOf("androidx.compose", "androidx.compose.foundation", "androidx.compose.ui"),
        ),
        OpenSourceLibrary(
            "AndroidX (Core, Activity, Lifecycle, Room, DataStore, WorkManager, Browser, WebKit)",
            APACHE,
            "https://developer.android.com/jetpack/androidx",
            listOf(
                "androidx.core",
                "androidx.activity",
                "androidx.lifecycle",
                "androidx.room",
                "androidx.datastore",
                "androidx.work",
                "androidx.browser",
                "androidx.webkit",
                "androidx.profileinstaller",
            ),
        ),
        OpenSourceLibrary("Kotlin coroutines", APACHE, "https://github.com/Kotlin/kotlinx.coroutines", listOf("org.jetbrains.kotlinx")),
        OpenSourceLibrary(
            "Kotlin serialization",
            APACHE,
            "https://github.com/Kotlin/kotlinx.serialization",
            listOf("org.jetbrains.kotlinx"),
        ),
        OpenSourceLibrary("OkHttp", APACHE, "https://github.com/square/okhttp", listOf("com.squareup.okhttp3")),
        OpenSourceLibrary("Retrofit", APACHE, "https://github.com/square/retrofit", listOf("com.squareup.retrofit2")),
        OpenSourceLibrary("Coil", APACHE, "https://github.com/coil-kt/coil", listOf("io.coil-kt.coil3")),
        OpenSourceLibrary(
            "Compose Rich Editor",
            APACHE,
            "https://github.com/MohamedRejeb/compose-rich-editor",
            listOf("com.mohamedrejeb.richeditor"),
        ),
        OpenSourceLibrary("Vico", APACHE, "https://github.com/patrykandpatrick/vico", listOf("com.patrykandpatrick.vico")),
        OpenSourceLibrary("Backdrop (Liquid Glass)", APACHE, "https://github.com/Kyant0/AndroidLiquidGlass", listOf("io.github.kyant0")),
        OpenSourceLibrary(
            "Multiplatform Markdown Renderer",
            APACHE,
            "https://github.com/mikepenz/multiplatform-markdown-renderer",
            listOf("com.mikepenz"),
        ),
        OpenSourceLibrary(
            "UnifiedPush connector",
            APACHE,
            "https://codeberg.org/UnifiedPush/android-connector",
            listOf("org.unifiedpush.android"),
        ),
        // Comes with the connector (it decrypts the push messages); no Maven group of its own in the catalog.
        OpenSourceLibrary("Tink", APACHE, "https://github.com/tink-crypto/tink-java", emptyList()),
        OpenSourceLibrary("Material Symbols", APACHE, "https://github.com/google/material-design-icons", emptyList()),
    )
