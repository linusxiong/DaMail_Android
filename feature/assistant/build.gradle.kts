plugins {
    alias(libs.plugins.damail.feature)
}

android { namespace = "app.damail.android.feature.assistant" }

dependencies {
    implementation(libs.markdown.renderer)
    implementation(libs.androidx.datastore.preferences)
    testImplementation(libs.androidx.activity.compose)
    testImplementation(libs.retrofit)
    testImplementation(libs.retrofit.kotlinx.serialization)
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
