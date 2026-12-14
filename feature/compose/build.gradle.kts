plugins {
    alias(libs.plugins.damail.feature)
}

android { namespace = "app.damail.android.feature.compose" }

dependencies {
    implementation(libs.richeditor.compose)
    implementation(libs.androidx.activity.compose)
    testImplementation(libs.retrofit)
}
