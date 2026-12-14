plugins {
    alias(libs.plugins.damail.feature)
}

android { namespace = "app.damail.android.feature.reader" }

dependencies {
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.browser)
}
