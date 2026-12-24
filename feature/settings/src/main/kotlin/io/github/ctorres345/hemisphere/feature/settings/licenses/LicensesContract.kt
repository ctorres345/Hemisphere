package io.github.ctorres345.hemisphere.feature.settings.licenses

import io.github.ctorres345.hemisphere.core.model.Licenses
import io.github.ctorres345.hemisphere.core.model.Settings

/**
 * Everything the Licenses screen shows: the list, or the license texts of [open].
 *
 * @param licenses null until they are read.
 * @param settings null until they are read. The layout pin in them picks the app bar, so the screen draws nothing
 *   until then and the bar never changes height.
 */
data class LicensesUiState(
    val licenses: Licenses? = null,
    val open: LicenseOwner? = null,
    val settings: Settings? = null,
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

    /** The saved settings changed, or were read for the first time. */
    data class SettingsLoaded(
        val settings: Settings,
    ) : LicensesResult

    data class Opened(
        val owner: LicenseOwner,
    ) : LicensesResult

    data object Closed : LicensesResult
}
