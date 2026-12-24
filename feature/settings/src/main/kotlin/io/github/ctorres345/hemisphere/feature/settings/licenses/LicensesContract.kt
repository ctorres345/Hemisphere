package io.github.ctorres345.hemisphere.feature.settings.licenses

import io.github.ctorres345.hemisphere.core.model.Licenses

/**
 * Everything the Licenses screen shows: the list, or the license texts of [open].
 *
 * @param licenses null until they are read.
 */
data class LicensesUiState(
    val licenses: Licenses? = null,
    val open: LicenseOwner? = null,
)

/** Whose license text is open. */
sealed interface LicenseOwner {
    data object App : LicenseOwner

    data class Library(
        val id: String,
    ) : LicenseOwner
}

sealed interface LicensesIntent {
    data class Open(
        val owner: LicenseOwner,
    ) : LicensesIntent

    /** Back from a license text to the list. */
    data object Close : LicensesIntent
}

sealed interface LicensesResult {
    data class Loaded(
        val licenses: Licenses,
    ) : LicensesResult

    data class Opened(
        val owner: LicenseOwner,
    ) : LicensesResult

    data object Closed : LicensesResult
}
