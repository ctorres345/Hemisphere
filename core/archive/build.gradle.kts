plugins {
    alias(libs.plugins.hemisphere.android.library)
    alias(libs.plugins.hemisphere.hilt)
}

dependencies {
    api(project(":core:model"))
    implementation(project(":core:fs"))
    implementation(libs.commons.compress)
    implementation(libs.xz)

    testImplementation(project(":core:fs-testing"))
}
