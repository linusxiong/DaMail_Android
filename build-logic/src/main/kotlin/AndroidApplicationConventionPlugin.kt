import com.android.build.api.dsl.ApplicationExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

class AndroidApplicationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.application")
        extensions.configure<ApplicationExtension> {
            configureCommon()
            // F-Droid requirement: no encrypted dependency metadata blob in the APK/AAB.
            dependenciesInfo {
                includeInApk = false
                includeInBundle = false
            }
        }
        configureKotlin()
    }
}
