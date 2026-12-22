plugins {
    alias(libs.plugins.damail.feature)
}

android {
    namespace = "app.damail.android.feature.mail"
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.datastore.preferences)
    testImplementation(libs.retrofit)
    testImplementation(libs.retrofit.kotlinx.serialization)
    // The mailboxes page is tested through the real composition (Robolectric), as the reader's overlays are.
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.compose.ui.test.manifest)
}
