import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.register

class AndroidApplicationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("com.android.application")
            pluginManager.apply("org.jetbrains.kotlin.plugin.compose")
            extensions.configure<ApplicationExtension> {
                configureAndroidCommon(this)
                namespace = "io.github.ctorres345.hemisphere"
                defaultConfig {
                    applicationId = "io.github.ctorres345.hemisphere"
                    minSdk = libs.version("android-minSdk").toInt()
                    targetSdk = libs.version("android-targetSdk").toInt()
                }
                buildFeatures.compose = true
                // F-Droid rebuilds the APK and compares it with ours (ADR 0003). The dependency-info block
                // is signed with a Google key, so it would never match and F-Droid flags it.
                dependenciesInfo {
                    includeInApk = false
                    includeInBundle = false
                }
            }
            configureKotlin()
            configureQuality()
            configureComposeDependencies()
            registerNoInternetPermissionCheck()
            registerNativeLibrariesCheck()
            configureLicenses()
        }
    }
}

/** Of the release only: every variant takes the same libraries. Runs from `./gradlew check`. */
private fun Project.registerNativeLibrariesCheck() {
    extensions.configure<ApplicationAndroidComponentsExtension> {
        onVariants(selector().withBuildType("release")) { variant ->
            val task = tasks.register<NativeLibrariesTask>("checkNativeLibraries") {
                mergedLibraries.set(variant.artifacts.get(SingleArtifact.MERGED_NATIVE_LIBS))
                marker.set(layout.buildDirectory.file("reports/native-libraries.txt"))
            }
            tasks.named("check").configure { dependsOn(task) }
        }
    }
}

/** ADR 0008: no INTERNET permission in v1, even one a library merges in. Runs from `./gradlew check`. */
private fun Project.registerNoInternetPermissionCheck() {
    extensions.configure<ApplicationAndroidComponentsExtension> {
        onVariants { variant ->
            val name = variant.name.replaceFirstChar { it.uppercase() }
            val task = tasks.register<NoInternetPermissionTask>("check${name}NoInternetPermission") {
                mergedManifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
                marker.set(layout.buildDirectory.file("reports/manifest/${variant.name}-no-internet.txt"))
            }
            tasks.named("check").configure { dependsOn(task) }
        }
    }
}
