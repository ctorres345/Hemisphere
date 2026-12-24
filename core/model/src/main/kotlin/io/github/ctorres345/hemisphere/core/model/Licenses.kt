package io.github.ctorres345.hemisphere.core.model

/**
 * The licenses the app shows, read from the APK.
 *
 * @param appLicense the full text of the app's own license.
 * @param libraries every library the release ships, sorted by name.
 */
data class Licenses(
    val appLicense: String,
    val libraries: List<LicensedLibrary>,
)

/** A library the app ships. [id] is its Maven `group:name`. */
data class LicensedLibrary(
    val id: String,
    val name: String,
    val version: String,
    val licenses: List<License>,
)

data class License(
    val name: String,
    val text: String,
)
