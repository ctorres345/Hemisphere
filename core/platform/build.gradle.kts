plugins {
    alias(libs.plugins.hemisphere.android.library)
    alias(libs.plugins.hemisphere.hilt)
}

dependencies {
    api(project(":core:model"))
    // ActivityResultContract for the SAF tree picker (TreePickerContract).
    implementation(libs.androidx.activity)
}
