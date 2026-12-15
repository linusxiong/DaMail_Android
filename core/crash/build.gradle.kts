plugins {
    alias(libs.plugins.damail.library)
    alias(libs.plugins.kotlin.serialization)
}

android { namespace = "app.damail.android.core.crash" }

// Deliberately depends on no other project module: it must work before the app graph exists
// (the uncaught-exception handler runs without DI) and stays testable on its own (ADR 0011).
dependencies {
    implementation(libs.okhttp)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
}
