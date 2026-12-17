plugins {
    alias(libs.plugins.hemisphere.android.library)
    alias(libs.plugins.hemisphere.hilt)
}

dependencies {
    api(project(":core:model"))
    implementation(libs.androidx.activity)
}
