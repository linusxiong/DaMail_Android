plugins {
    alias(libs.plugins.damail.feature)
}

android {
    namespace = "app.damail.android.feature.reader"
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.core.ktx)

    // Unit tests build a real Retrofit stack against MockWebServer.
    testImplementation(libs.retrofit)
    testImplementation(libs.retrofit.kotlinx.serialization)
    // Smoke test that the message UI composes (Robolectric); real WebView behaviour needs a device.
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.androidx.activity.compose)
    testImplementation(libs.compose.ui.test.manifest)
}
