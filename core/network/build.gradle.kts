plugins {
    alias(libs.plugins.damail.library)
    alias(libs.plugins.kotlin.serialization)
}

android { namespace = "app.damail.android.core.network" }

dependencies {
    api(projects.core.model)
    api(libs.okhttp)
    implementation(libs.okhttp.sse)
    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.okhttp.mockwebserver)
}
