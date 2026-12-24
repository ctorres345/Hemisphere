plugins {
    alias(libs.plugins.hemisphere.android.library.compose)
    alias(libs.plugins.hemisphere.design.tokens)
    alias(libs.plugins.hemisphere.screenshot)
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.compose.material3)
}
