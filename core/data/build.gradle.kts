plugins {
    alias(libs.plugins.damail.library)
    alias(libs.plugins.damail.room)
    alias(libs.plugins.kotlin.serialization)
}

android { namespace = "app.damail.android.core.data" }

dependencies {
    api(projects.core.model)
    api(projects.core.network)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
}
