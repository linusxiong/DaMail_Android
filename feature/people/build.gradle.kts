plugins {
    alias(libs.plugins.damail.feature)
}

android {
    namespace = "app.damail.android.feature.people"
    // Robolectric needs the merged manifest to start the test activity of compose-ui-test-manifest.
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    testImplementation(libs.compose.ui.test.junit4)
    // Sheets and popups handle the back gesture through the activity's navigation event dispatcher.
    testImplementation(libs.androidx.activity.compose)
    testImplementation(libs.compose.ui.test.manifest)
}
