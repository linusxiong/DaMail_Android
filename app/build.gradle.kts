plugins {
    alias(libs.plugins.damail.application)
    alias(libs.plugins.damail.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Release signing comes from the environment (CI secrets or a local shell); never from the repo.
// Without it, release builds are unsigned (that is what F-Droid builds and then verifies).
val releaseKeystore: String? = System.getenv("DAMAIL_KEYSTORE_PATH")

// Crash reports go to this Sentry-compatible project, and only after the user agrees (ADR crash reporting).
// It is an ingest-only public key: it can send events and read nothing, so it is safe to commit.
// -Pdamail.crashDsn=<dsn> points a build elsewhere; -Pdamail.crashDsn= (empty) turns uploading off.
val crashDsn: String =
    providers.gradleProperty("damail.crashDsn").getOrElse("https://99ba3401cdf24b798f2829c839c6a261@app.glitchtip.com/30550")

// In-app updates (ADR 0027) read the self-hosted F-Droid repository and only install APKs signed with the release key.
// Official F-Droid builds pass -Pdamail.updateIndex= (empty), which switches the updater off; so does any other signer.
val updateIndex: String =
    providers.gradleProperty("damail.updateIndex").getOrElse("https://linusxiong.github.io/DaMail_Android/repo/index-v2.json")
val updateSigner: String =
    providers.gradleProperty("damail.updateSigner").getOrElse("564338bd3eab48c2594cde9865ae496848b39c093d06044dd04954e30e603004")

android {
    namespace = "app.damail.android"

    defaultConfig {
        applicationId = "app.damail.android"
        // Literal values on purpose: F-Droid's update checker reads them from this file.
        // Bump both, then tag vX.Y.Z (docs/spec/release.md).
        // Code scheme: major * 10000 + minor * 100 + patch.
        versionCode = 10201
        versionName = "1.2.1"
        buildConfigField("String", "CRASH_DSN", "\"$crashDsn\"")
        buildConfigField("String", "UPDATE_INDEX", "\"$updateIndex\"")
        buildConfigField("String", "UPDATE_SIGNER", "\"$updateSigner\"")
    }

    androidResources {
        localeFilters += listOf("en", "zh-rCN")
        generateLocaleConfig = true
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("DAMAIL_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("DAMAIL_KEY_ALIAS")
                keyPassword = System.getenv("DAMAIL_KEY_PASSWORD")
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        debug {
            // -Pdamail.idSuffix=.x installs a parallel worktree's build next to the others (tools/emu-lock).
            applicationIdSuffix = ".debug" + providers.gradleProperty("damail.idSuffix").getOrElse("")
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
        // What users get, but installable next to the other builds and open to profilers (docs/spec/performance.md).
        create("perf") {
            initWith(getByName("release"))
            applicationIdSuffix = ".debug.perf" + providers.gradleProperty("damail.idSuffix").getOrElse("")
            versionNameSuffix = "-perf"
            signingConfig = signingConfigs.getByName("debug")
            isProfileable = true
            matchingFallbacks += "release"
            // For tools/perf/baseline-profile.py: a profile is recorded with the names of the source, R8 renames it in each build.
            if (providers.gradleProperty("damail.unminified").isPresent) {
                isMinifyEnabled = false
                isShrinkResources = false
            }
        }
    }

    // The perf build is a release build: its sources too.
    sourceSets
        .getByName("perf")
        .kotlin.directories
        .add("src/release/kotlin")

    buildFeatures { buildConfig = true }

    packaging {
        resources.excludes +=
            setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "DebugProbesKt.bin",
                "/META-INF/*.version",
                "kotlin-tooling-metadata.json",
                // protobuf-java comes in through Tink (UnifiedPush connector); R8 removes the code, these sources stay behind.
                "/google/protobuf/*.proto",
            )
    }
}

dependencies {
    implementation(projects.core.model)
    implementation(projects.core.network)
    implementation(projects.core.data)
    implementation(projects.core.ui)
    implementation(projects.core.crash)
    implementation(projects.feature.auth)
    implementation(projects.feature.mail)
    implementation(projects.feature.reader)
    implementation(projects.feature.compose)
    implementation(projects.feature.outbox)
    implementation(projects.feature.home)
    implementation(projects.feature.people)
    implementation(projects.feature.assistant)
    implementation(projects.feature.settings)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.miuix.ui)
    implementation(libs.miuix.nav)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.compose.ui.test.manifest)
}
