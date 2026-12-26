plugins {
    alias(libs.plugins.hemisphere.android.library.compose)
    alias(libs.plugins.hemisphere.hilt)
    alias(libs.plugins.hemisphere.screenshot)
}

dependencies {
    implementation(project(":core:domain"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:mvi"))
    implementation(libs.androidx.lifecycle.runtime.compose)
}
