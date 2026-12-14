plugins {
    alias(libs.plugins.damail.feature)
}

android { namespace = "app.damail.android.feature.home" }

dependencies {
    implementation(libs.vico.compose)
}
