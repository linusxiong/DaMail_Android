plugins {
    alias(libs.plugins.damail.feature)
}

android { namespace = "app.damail.android.feature.mail" }

dependencies {
    implementation(libs.androidx.activity.compose)
    testImplementation(libs.retrofit)
    testImplementation(libs.retrofit.kotlinx.serialization)
}
