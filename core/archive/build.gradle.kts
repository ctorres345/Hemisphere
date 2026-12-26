import org.gradle.internal.os.OperatingSystem

plugins {
    alias(libs.plugins.hemisphere.android.library)
    alias(libs.plugins.hemisphere.hilt)
}

android {
    // The rar unpacker (src/main/cpp/README.md).
    ndkVersion = libs.versions.ndk.get()
    defaultConfig {
        ndk.abiFilters += setOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
        consumerProguardFiles("consumer-rules.pro")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    externalNativeBuild.cmake {
        path = file("src/main/cpp/CMakeLists.txt")
        version = libs.versions.cmake.get()
    }
    // The archives RarOnDeviceTest reads.
    sourceSets.named("androidTest") { resources.directories += "src/test/resources" }
}

// The unit tests run on the computer that builds, so they need the rar unpacker built for it, by its own C compiler.
val hostRar = layout.buildDirectory.dir("host-rar")
val buildHostRar =
    tasks.register<Exec>("buildHostRar") {
        val cpp = layout.projectDirectory.dir("src/main/cpp")
        val sources = cpp.asFileTree.matching { include("*.c", "libarchive/*.c") }
        val java = javaToolchains.compilerFor { languageVersion = JavaLanguageVersion.of(libs.versions.jdk.get()) }
        val includes =
            java
                .get()
                .metadata.installationPath
                .dir("include")
        val isMac = OperatingSystem.current().isMacOsX
        inputs.dir(cpp).withPathSensitivity(PathSensitivity.RELATIVE)
        outputs.dir(hostRar)
        executable = "cc"
        args("-shared", "-fPIC", "-std=gnu11", "-O2", "-fvisibility=hidden", "-DPLATFORM_CONFIG_H=\"config.h\"")
        args("-I$cpp", "-I$cpp/libarchive", "-I$includes", "-I$includes/${if (isMac) "darwin" else "linux"}")
        args(sources.files.sorted())
        args("-o", hostRar.get().file(System.mapLibraryName("hemisphere-rar")))
    }
tasks.withType<Test>().configureEach {
    inputs.files(buildHostRar).withPropertyName("hostRar").withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("java.library.path", hostRar.get().asFile.path)
}

dependencies {
    api(project(":core:model"))
    implementation(project(":core:fs"))
    implementation(libs.commons.compress)
    implementation(libs.xz)
    implementation(libs.zip4j)

    testImplementation(project(":core:fs-testing"))
    androidTestImplementation(project(":core:fs-testing"))
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
