plugins {
    alias(libs.plugins.damail.feature)
}

android { namespace = "app.damail.android.feature.assistant" }

dependencies {
    implementation(libs.markdown.renderer)
    implementation(libs.androidx.datastore.preferences)
    testImplementation(libs.retrofit)
    testImplementation(libs.retrofit.kotlinx.serialization)
}
