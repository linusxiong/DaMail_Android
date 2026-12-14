import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies
import org.gradle.kotlin.dsl.project

/** A feature module: library + Compose + the core modules every screen needs. */
class AndroidFeatureConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("damail.android.library")
        pluginManager.apply("damail.android.compose")
        pluginManager.apply("org.jetbrains.kotlin.plugin.serialization")
        dependencies {
            add("implementation", project(":core:model"))
            add("implementation", project(":core:network"))
            add("implementation", project(":core:data"))
            add("implementation", project(":core:ui"))
            add("implementation", catalog.lib("miuix-ui"))
            add("implementation", catalog.lib("miuix-preference"))
            add("implementation", catalog.lib("miuix-nav"))
            add("implementation", catalog.lib("androidx-lifecycle-runtime-compose"))
            add("implementation", catalog.lib("androidx-lifecycle-viewmodel-compose"))
            add("implementation", catalog.lib("kotlinx-coroutines-android"))
            add("implementation", catalog.lib("kotlinx-serialization-json"))
            add("testImplementation", catalog.lib("okhttp-mockwebserver"))
            add("testImplementation", catalog.lib("robolectric"))
        }
    }
}
