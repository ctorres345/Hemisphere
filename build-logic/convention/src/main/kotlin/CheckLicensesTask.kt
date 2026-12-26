import groovy.json.JsonSlurper
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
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

    /** As [shipped], for what is built from source in this repository and so is in no classpath. */
    @get:Input
    abstract val vendored: MapProperty<String, String>

    /** The native code that is built from source. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val listing: RegularFileProperty

    @get:OutputFile
    abstract val marker: RegularFileProperty

    @TaskAction
    fun check() {
        val problems =
            LicenseRules.problems(shipped.get(), vendored.get(), listing.get().asFile.readText()) +
                LicenseRules.fromUnrar(sources.files.associate { it.name to it.readText() })
        if (problems.isNotEmpty()) {
            throw GradleException(
                "The app's license list is not complete (docs/agents/licenses.md):\n" + problems.joinToString("\n") { "  - $it" },
            )
        }
        marker.get().asFile.writeText("${shipped.get().size + vendored.get().size} shipped libraries are listed.\n")
    }
}

internal object LicenseRules {
    /** One line per shipped library that [listing] leaves out and per license in it without a text. */
    fun problems(
        shipped: Map<String, String>,
        vendored: Map<String, String>,
        listing: String,
    ): List<String> {
        val json = JsonSlurper().parseText(listing) as Map<*, *>
        val listed = (json["libraries"] as List<*>).map { it as Map<*, *> }.map { "${it["uniqueId"]}:${it["artifactVersion"]}" }.toSet()
        val licenses = (json["licenses"] as Map<*, *>).mapValues { (_, license) -> license as Map<*, *> }
        if (shipped.isEmpty()) return listOf("No shipped library was found, so nothing was compared.")
        val missing =
            (shipped + vendored)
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

    /** The [sources], name to text, that say they are from unRAR. Its license does not allow use in a GPL app. */
    fun fromUnrar(sources: Map<String, String>): List<String> {
        if (sources.isEmpty()) return listOf("No native code was found, so none was searched for unRAR.")
        val signs = Regex("unrar|roshal", RegexOption.IGNORE_CASE)
        return sources
            .filter { (name, text) -> signs in name || signs in text }
            .keys
            .sorted()
            .map { "$it is from unRAR, which the GPL does not allow (ADR 0004)." }
    }

    /** The version of the libarchive that [header], its `archive.h`, is from. */
    fun libarchiveVersion(header: String): String =
        Regex("""ARCHIVE_VERSION_ONLY_STRING\s+"([^"]+)"""").find(header)?.groupValues?.get(1)
            ?: throw GradleException("archive.h has no ARCHIVE_VERSION_ONLY_STRING.")
}
