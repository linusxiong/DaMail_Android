plugins {
    alias(libs.plugins.damail.feature)
}

android { namespace = "app.damail.android.feature.settings" }

dependencies {
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.browser)
}
