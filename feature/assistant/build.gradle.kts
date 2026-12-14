plugins {
    alias(libs.plugins.damail.feature)
}

android { namespace = "app.damail.android.feature.assistant" }

dependencies {
    implementation(libs.markdown.renderer)
}
