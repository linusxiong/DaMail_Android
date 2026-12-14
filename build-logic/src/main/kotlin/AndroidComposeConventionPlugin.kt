import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies
import org.jetbrains.kotlin.compose.compiler.gradle.ComposeCompilerGradlePluginExtension

class AndroidComposeConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("org.jetbrains.kotlin.plugin.compose")
        pluginManager.withPlugin("com.android.application") {
            extensions.configure<ApplicationExtension> { buildFeatures.compose = true }
        }
        pluginManager.withPlugin("com.android.library") {
            extensions.configure<LibraryExtension> { buildFeatures.compose = true }
        }
        extensions.configure<ComposeCompilerGradlePluginExtension> {
            // No stability config on purpose: strong skipping compares by instance; forcing model
            // classes with lists to be "stable" would add O(n) equals() (docs/spec/performance.md).
            // ./gradlew assembleRelease -PcomposeReports=true → build/compose-reports
            if (providers.gradleProperty("composeReports").orNull == "true") {
                reportsDestination.set(layout.buildDirectory.dir("compose-reports"))
                metricsDestination.set(layout.buildDirectory.dir("compose-metrics"))
            }
        }
        dependencies {
            val bom = platform(catalog.lib("compose-bom"))
            add("implementation", bom)
            add("implementation", catalog.lib("compose-foundation"))
            add("implementation", catalog.lib("compose-ui"))
            add("implementation", catalog.lib("compose-ui-tooling-preview"))
            add("debugImplementation", catalog.lib("compose-ui-tooling"))
            add("testImplementation", bom)
        }
    }
}
