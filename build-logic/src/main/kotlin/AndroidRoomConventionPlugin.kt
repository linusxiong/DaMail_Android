import com.google.devtools.ksp.gradle.KspExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies

class AndroidRoomConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.google.devtools.ksp")
        extensions.configure<KspExtension> {
            arg("room.schemaLocation", layout.projectDirectory.dir("schemas").asFile.absolutePath)
            arg("room.generateKotlin", "true")
        }
        dependencies {
            add("implementation", catalog.lib("androidx-room-runtime"))
            add("implementation", catalog.lib("androidx-room-ktx"))
            add("ksp", catalog.lib("androidx-room-compiler"))
        }
    }
}
