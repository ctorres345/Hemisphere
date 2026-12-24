plugins {
    alias(libs.plugins.hemisphere.android.library.compose)
}

dependencies {
    implementation(project(":core:designsystem"))
    implementation(project(":core:data"))
    // A dialog has a back dispatcher of its own (androidx.activity), which Ⓑ must ask.
    implementation(libs.androidx.activity)

    // Builds real KeyEvent and MotionEvent objects for the tracker tests (HEM-74).
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.compose.ui.test.manifest)
}
