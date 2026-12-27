import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.mikepenz.aboutlibraries.plugin.AboutLibrariesExtension
import com.mikepenz.aboutlibraries.plugin.AboutLibrariesTask
import com.mikepenz.aboutlibraries.plugin.StrictMode
import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.provider.Provider
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.register

/** What a release ships; debug builds list the same, so tests read the release's list. */
private const val SHIPPED_CLASSPATH = "releaseRuntimeClasspath"

/** It is built from source in `core:archive`, so it is in no classpath. */
private const val LIBARCHIVE = "org.libarchive:libarchive"
private const val NATIVE_CODE = "core/archive/src/main/cpp"
private const val LIBARCHIVE_HEADER = "$NATIVE_CODE/libarchive/archive.h"

/** The app's font, a file in `core:designsystem`, so it is in no classpath either. */
private const val FONT = "org.brailleinstitute:atkinson-hyperlegible-next"

/** The assets the Licenses screen reads (`AssetLicensesRepository` in `core:data`). */
private const val LIBRARIES_ASSET = "licenses/libraries.json"
private const val APP_LICENSE_ASSET = "licenses/app.txt"

/**
 * Puts the app's license and a list of every library a release ships, with its license, in the APK, and
 * adds `checkLicenses` to `./gradlew check` (docs/agents/licenses.md).
 *
 * The list has no build date, so builds stay reproducible (ADR 0003).
 */
internal fun Project.configureLicenses() {
    pluginManager.apply("com.mikepenz.aboutlibraries.plugin")
    extensions.configure<AboutLibrariesExtension> {
        // License texts come from config/aboutlibraries, never the network.
        offlineMode.set(true)
        collect.configPath.set(rootProject.layout.projectDirectory.dir("config/aboutlibraries"))
        collect.filterVariants.add("release")
        // A BOM only picks versions; nothing of it ships.
        collect.includePlatform.set(false)
        export.excludeFields.addAll("description", "developers", "organization", "scm", "funding", "website")
        library.requireLicense.set(true)
        license.strictMode.set(StrictMode.FAIL)
        license.allowedLicenses.add("Apache-2.0")
        // These texts name their copyright holder, so each library under them needs its own.
        license.allowedLicensesMap.put("0BSD", listOf("org.tukaani:xz"))
        license.allowedLicensesMap.put("BSD-2-Clause", listOf(LIBARCHIVE))
        license.allowedLicensesMap.put("MIT", listOf("org.slf4j:slf4j-api"))
        license.allowedLicensesMap.put("OFL-1.1", listOf(FONT))
        license.allowedLicensesMap.put("BSD-3-Clause", listOf("androidx.datastore:datastore-preferences-external-protobuf"))
    }
    val listLibraries =
        tasks.register<AboutLibrariesTask>("listLibraryLicenses") {
            variant.set(SHIPPED_CLASSPATH)
            outputDirectory.convention(layout.buildDirectory.dir("generated/licenses/libraries"))
            configureOutputFile(outputDirectory.file(LIBRARIES_ASSET))
            configure()
        }
    val copyAppLicense =
        tasks.register<CopyAppLicenseTask>("copyAppLicense") {
            license.set(rootProject.layout.projectDirectory.file("LICENSE"))
            asset.set(APP_LICENSE_ASSET)
        }
    val check =
        tasks.register<CheckLicensesTask>("checkLicenses") {
            group = "verification"
            description = "Fails when a library the release ships is not in the app's license list, or its license has no text."
            listing.set(listLibraries.flatMap { it.outputDirectory.file(LIBRARIES_ASSET) })
            marker.set(layout.buildDirectory.file("reports/licenses/check.txt"))
            val header = providers.fileContents(rootProject.layout.projectDirectory.file(LIBARCHIVE_HEADER)).asText
            sources.from(rootProject.layout.projectDirectory.dir(NATIVE_CODE).asFileTree.matching { exclude("**/*.md") })
            vendored.putAll(header.map { mapOf("$LIBARCHIVE:${LicenseRules.libarchiveVersion(it)}" to LIBARCHIVE) })
        }
    tasks.named("check").configure { dependsOn(check) }
    extensions.configure<ApplicationAndroidComponentsExtension> {
        onVariants { variant ->
            variant.sources.assets?.addGeneratedSourceDirectory(listLibraries, AboutLibrariesTask::outputDirectory)
            variant.sources.assets?.addGeneratedSourceDirectory(copyAppLicense, CopyAppLicenseTask::outputDirectory)
            if (variant.runtimeConfiguration.name == SHIPPED_CLASSPATH) {
                check.configure { shipped.set(shippedLibraries(variant.runtimeConfiguration)) }
            }
        }
    }
}

/**
 * `group:name:version` of every library file on [classpath], to the `group:name` it may be listed under. A file
 * that is no Maven library (`files("x.jar")`) keeps its file name, so the check reports it.
 */
private fun shippedLibraries(classpath: Configuration): Provider<Map<String, String>> {
    val publishedAs = classpath.incoming.resolutionResult.rootComponent.map(::publishedAs)
    val files =
        classpath.incoming
            .artifactView { componentFilter { it !is ProjectComponentIdentifier } }
            .artifacts.resolvedArtifacts
    return files.zip(publishedAs) { artifacts, names ->
        artifacts
            .map { it.id.componentIdentifier }
            .associate { id ->
                val listedAs = (id as? ModuleComponentIdentifier)?.moduleId ?: id.displayName
                id.displayName to (names[listedAs] ?: listedAs)
            }
    }
}

/**
 * A multiplatform library ships as a platform module (`collection-jvm`) and is listed under the module it is
 * published as (`collection`). Maps the first to the second.
 */
private fun publishedAs(root: ResolvedComponentResult): Map<String, String> {
    val seen = mutableSetOf(root)
    val queue = ArrayDeque(seen)
    while (queue.isNotEmpty()) {
        queue
            .removeFirst()
            .dependencies
            .filterIsInstance<ResolvedDependencyResult>()
            .map { it.selected }
            .filterTo(queue) { seen.add(it) }
    }
    return buildMap {
        for (component in seen) {
            val published = component.id as? ModuleComponentIdentifier ?: continue
            for (variant in component.variants) {
                val platform = variant.externalVariant.orElse(null)?.owner as? ModuleComponentIdentifier ?: continue
                put(platform.moduleId, published.moduleId)
            }
        }
    }
}

private val ModuleComponentIdentifier.moduleId get() = "$group:$module"
