plugins {
    alias(libs.plugins.damail.library)
    alias(libs.plugins.kotlin.serialization)
}

android { namespace = "app.damail.android.core.model" }

dependencies {
    api(libs.kotlinx.serialization.json)
}
