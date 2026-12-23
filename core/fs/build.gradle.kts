import com.android.build.api.variant.HostTestBuilder

plugins {
    alias(libs.plugins.hemisphere.android.library)
    alias(libs.plugins.hemisphere.hilt)
}

android {
    buildFeatures.buildConfig = true
    // ShareUriProviderTest reads the real res/xml/share_paths.xml.
    testOptions.unitTests.isIncludeAndroidResources = true
    // SafProviderContractTest runs on an emulator against a granted SD card tree (core/fs/src/androidTest/README.md).
    defaultConfig.testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    // Sample files are for development only: a release install starts with an empty home (HEM-9).
    // The app's release build uses this module's release variant, so it gets the release value.
    // testDebug and testRelease list a new home with these values, so a wrong one fails `./gradlew check`.
    buildTypes {
        debug { buildConfigField("boolean", "SEED_SAMPLES", "true") }
        release { buildConfigField("boolean", "SEED_SAMPLES", "false") }
    }
}

// AGP 9 makes unit tests for the debug build only; the release ones guard SEED_SAMPLES.
androidComponents {
    beforeVariants(selector().withBuildType("release")) { variant ->
        variant.hostTests[HostTestBuilder.UNIT_TEST_TYPE]?.enable = true
    }
}

dependencies {
    api(project(":core:model"))
    api(libs.kotlinx.coroutines.core)
    implementation(project(":core:platform"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.process)
    testImplementation(libs.robolectric)
    // The contract suite; core:fs-testing is built on core:fs, so tests only (architecture §2).
    testImplementation(project(":core:fs-testing"))
    androidTestImplementation(project(":core:fs-testing"))
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.uiautomator)
}
