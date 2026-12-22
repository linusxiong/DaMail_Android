plugins {
    alias(libs.plugins.damail.feature)
}

android { namespace = "app.damail.android.feature.outbox" }

dependencies {
    testImplementation(libs.retrofit)
    testImplementation(libs.compose.ui.test.junit4)
    // Dialogs handle the back gesture through the activity's navigation event dispatcher.
    testImplementation(libs.androidx.activity.compose)
    debugImplementation(libs.compose.ui.test.manifest)
}
