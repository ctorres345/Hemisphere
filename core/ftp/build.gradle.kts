plugins {
    alias(libs.plugins.hemisphere.android.library)
    alias(libs.plugins.hemisphere.hilt)
}

dependencies {
    api(project(":core:model"))
    api(libs.kotlinx.coroutines.core)
    implementation(project(":core:fs"))
    implementation(project(":core:jobs"))
    implementation(project(":core:data"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.ftpserver.core)
    // Named here for its version: FtpServer asks for an older one with known holes.
    implementation(libs.mina.core)

    // The data layer tests against InMemoryProvider without core:testing (architecture §2).
    testImplementation(project(":core:fs-testing"))
    testImplementation(libs.commons.net)
    testImplementation(libs.robolectric)
    testImplementation(libs.kotlinx.coroutines.test)
}
