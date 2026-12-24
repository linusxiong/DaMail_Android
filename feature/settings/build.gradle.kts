plugins {
    alias(libs.plugins.damail.feature)
}

android { namespace = "app.damail.android.feature.settings" }

dependencies {
    implementation(projects.core.crash)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.unifiedpush.connector)
    // Only its manifest receivers are used: the distributor inside the app (ADR 0026).
    runtimeOnly(libs.unifiedpush.fcm)

    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.retrofit)
    testImplementation(libs.retrofit.kotlinx.serialization)
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
