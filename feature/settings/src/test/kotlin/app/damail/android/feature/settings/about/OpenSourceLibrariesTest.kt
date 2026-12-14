package app.damail.android.feature.settings.about

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class OpenSourceLibrariesTest {
    /** Maven groups of the libraries that ship in the app, read from the version catalog. */
    private fun shippedGroups(): Set<String> {
        // Unit tests run with the module directory as working directory.
        val catalog = generateSequence(File("").absoluteFile) {
            it.parentFile
        }.map { File(it, "gradle/libs.versions.toml") }.first { it.exists() }
        var section = ""
        var inLibraries = false
        val groups = sortedSetOf<String>()
        catalog.forEachLine { line ->
            when {
                line.startsWith("[") -> inLibraries = line.trim() == "[libraries]"

                inLibraries && line.startsWith("#") -> section = line.removePrefix("#").trim()

                inLibraries && section != "Build logic" && section != "Test" ->
                    Regex("""module\s*=\s*"([^":]+):""").find(line)?.let { groups += it.groupValues[1] }
            }
        }
        return groups
    }

    @Test
    fun `every library in the catalog is covered by an entry`() {
        val covered = OpenSourceLibraries.flatMap { it.groups }.toSet()
        val missing = shippedGroups().filter { group -> covered.none { group == it || group.startsWith("$it.") } }
        assertTrue("Add these Maven groups to OpenSourceLibraries: $missing", missing.isEmpty())
    }

    @Test
    fun `entries are well formed`() {
        assertTrue(OpenSourceLibraries.all { it.name.isNotBlank() && it.license.isNotBlank() && it.url.startsWith("https://") })
        assertTrue(OpenSourceLibraries.map { it.name }.toSet().size == OpenSourceLibraries.size)
    }
}
