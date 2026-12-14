plugins {
    alias(libs.plugins.damail.feature)
}

android { namespace = "app.damail.android.feature.outbox" }

dependencies {
    testImplementation(libs.retrofit)
}
