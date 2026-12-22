plugins {
    alias(libs.plugins.damail.feature)
}

android {
    namespace = "app.damail.android.feature.home"
    // Robolectric needs the merged manifest to start the test activity of compose-ui-test-manifest.
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation(libs.vico.compose)
    testImplementation(libs.compose.ui.test.junit4)
    // Dialogs handle the back gesture through the activity's navigation event dispatcher.
    testImplementation(libs.androidx.activity.compose)
    testImplementation(libs.compose.ui.test.manifest)
}
