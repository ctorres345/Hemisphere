import groovy.json.JsonSlurper
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

/** Compares the generated license list with the files the release really ships. */
@DisableCachingByDefault(because = "Reading one small file is faster than the cache")
abstract class CheckLicensesTask : DefaultTask() {
    /** `group:name:version` of each library file, to the `group:name` it may be listed under. */
    @get:Input
    abstract val shipped: MapProperty<String, String>

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val listing: RegularFileProperty

    @get:OutputFile
    abstract val marker: RegularFileProperty

    @TaskAction
    fun check() {
        val problems = LicenseRules.problems(shipped.get(), listing.get().asFile.readText())
        if (problems.isNotEmpty()) {
            throw GradleException(
                "The app's license list is not complete (docs/agents/licenses.md):\n" + problems.joinToString("\n") { "  - $it" },
            )
        }
        marker.get().asFile.writeText("${shipped.get().size} shipped libraries are listed.\n")
    }
}

internal object LicenseRules {
    /** One line per shipped library that [listing] leaves out and per license in it without a text. */
    fun problems(
        shipped: Map<String, String>,
        listing: String,
    ): List<String> {
        val json = JsonSlurper().parseText(listing) as Map<*, *>
        val listed = (json["libraries"] as List<*>).map { it as Map<*, *> }.map { "${it["uniqueId"]}:${it["artifactVersion"]}" }.toSet()
        val licenses = (json["licenses"] as Map<*, *>).mapValues { (_, license) -> license as Map<*, *> }
        if (shipped.isEmpty()) return listOf("No shipped library was found, so nothing was compared.")
        val missing =
            shipped
                .filter { (library, publishedAs) ->
                    library !in listed && "$publishedAs:${library.substringAfterLast(':')}" !in listed
                }.keys
                .sorted()
                .map { "$it ships but is not listed." }
        val withoutText =
            licenses
                .filterValues { (it["content"] as? String).isNullOrBlank() }
                .keys
                .map { "$it has no text. Add config/aboutlibraries/licenses/$it.json." }
        return missing + withoutText
    }
}
