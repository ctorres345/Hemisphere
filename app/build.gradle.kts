plugins {
    alias(libs.plugins.hemisphere.android.application)
    alias(libs.plugins.hemisphere.hilt)
    alias(libs.plugins.kotlin.serialization)
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:input"))
    implementation(project(":core:platform"))
    implementation(project(":core:domain"))
    implementation(project(":core:fs"))
    implementation(project(":core:jobs"))
    implementation(project(":core:data"))
    implementation(project(":core:ftp"))
    implementation(project(":core:mvi"))
    implementation(project(":feature:browser"))
    implementation(project(":feature:crash"))
    implementation(project(":feature:editor"))
    implementation(project(":feature:ftp"))
    implementation(project(":feature:jobs"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:trash"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.compose.material3)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.kotlinx.serialization.core)
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.konsist)
    // LiveThemeTest renders the app theme with Robolectric.
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.compose.ui.test.manifest)
    // BackupRulesTest asks DataStore where it puts the settings file.
    testImplementation(libs.androidx.datastore.preferences)
}

android {
    defaultConfig {
        // Settings shows the name (About). "-dev" until the first release sets its own.
        versionCode = 1
        versionName = "0.3.0-dev"
    }
    // Robolectric reads the merged resources for LiveThemeTest.
    testOptions.unitTests.isIncludeAndroidResources = true
    // The Apache libraries' notices must ship; the build drops them by default (docs/agents/licenses.md).
    packaging.resources {
        excludes -= setOf("/META-INF/NOTICE.txt", "/META-INF/NOTICE")
        merges += setOf("/META-INF/NOTICE.txt", "/META-INF/NOTICE")
        // Lists of what each FTP library was built with. The Licenses screen has what ships.
        excludes += "/META-INF/DEPENDENCIES"
    }
}

// Konsist reads every module's sources from disk, so they are inputs of the tests that run it;
// otherwise the build cache could skip the layer rules after a source-only change.
tasks.withType<Test>().configureEach {
    inputs
        .files(
            rootProject.fileTree(rootDir) {
                include("*/src/**/*.kt", "*/*/src/**/*.kt")
                // Which text names each module uses.
                include("*/src/main/res/values/strings.xml", "*/*/src/main/res/values/strings.xml")
                exclude("**/build/**")
            },
        ).withPropertyName("konsistSources")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

// Robolectric keeps the resources of each Android version a test ran on in memory, and these tests use seven. The
// default 512 MB was not enough for that: a run failed with OutOfMemoryError now and then.
tasks.withType<Test>().configureEach {
    maxHeapSize = "1g"
}

// MergedManifestTest reads the merged manifest of the debug and release variants. The unit-test tasks depend on
// the manifest merge of both, so the test never reads a stale or missing file; each file is also a task input.
tasks.withType<Test>().configureEach {
    listOf("Debug", "Release").forEach { variant ->
        val merged =
            layout.buildDirectory.file(
                "intermediates/merged_manifests/${variant.lowercase()}/process${variant}Manifest/AndroidManifest.xml",
            )
        dependsOn("process${variant}Manifest")
        inputs.file(merged).withPropertyName("mergedManifest$variant").withPathSensitivity(PathSensitivity.NONE)
        systemProperty("hemisphere.mergedManifest.${variant.lowercase()}", merged.get().asFile.absolutePath)
    }
}
