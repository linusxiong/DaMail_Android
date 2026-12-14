import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.getByType

/** Shared SDK levels. Changing these is an ADR-level decision (docs/adr/0002-platform.md). */
object Sdk {
    const val COMPILE = 37
    const val COMPILE_MINOR = 2
    const val TARGET = 37
    const val MIN = 31
    val JAVA = JavaVersion.VERSION_21
}

internal val Project.catalog: VersionCatalog
    get() = extensions.getByType<VersionCatalogsExtension>().named("libs")

internal fun VersionCatalog.lib(alias: String) = findLibrary(alias).get()

@Suppress("UnstableApiUsage")
internal fun ApplicationExtension.configureCommon() {
    compileSdk {
        version = release(Sdk.COMPILE) { minorApiLevel = Sdk.COMPILE_MINOR }
    }
    defaultConfig {
        minSdk = Sdk.MIN
        targetSdk = Sdk.TARGET
    }
    compileOptions {
        sourceCompatibility = Sdk.JAVA
        targetCompatibility = Sdk.JAVA
    }
    testOptions.unitTests {
        isIncludeAndroidResources = true
        isReturnDefaultValues = true
    }
    lint {
        warningsAsErrors = false
        abortOnError = true
        checkDependencies = true
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
    }
}

@Suppress("UnstableApiUsage")
internal fun LibraryExtension.configureCommon() {
    compileSdk {
        version = release(Sdk.COMPILE) { minorApiLevel = Sdk.COMPILE_MINOR }
    }
    defaultConfig {
        minSdk = Sdk.MIN
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = Sdk.JAVA
        targetCompatibility = Sdk.JAVA
    }
    testOptions.unitTests {
        isIncludeAndroidResources = true
        isReturnDefaultValues = true
    }
    lint {
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
    }
}
