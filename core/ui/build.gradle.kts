plugins {
    alias(libs.plugins.damail.library)
    alias(libs.plugins.damail.compose)
    alias(libs.plugins.kotlin.serialization)
}

android { namespace = "app.damail.android.core.ui" }

dependencies {
    api(projects.core.model)
    api(projects.core.data)
    implementation(projects.core.network)
    api(libs.miuix.ui)
    api(libs.miuix.nav)
    api(libs.miuix.preference)
    api(libs.kyant.backdrop)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    api(libs.androidx.lifecycle.viewmodel.compose)

    testImplementation(libs.robolectric)
    testImplementation(libs.compose.ui.test.junit4)
    // Dialogs handle the back gesture through the activity's navigation event dispatcher.
    testImplementation(libs.androidx.activity.compose)
    testImplementation(libs.compose.ui.test.manifest)
}
