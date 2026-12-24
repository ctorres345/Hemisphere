package io.github.ctorres345.hemisphere.core.data.licenses

import io.github.ctorres345.hemisphere.core.model.Licenses

/** The app's license and those of the libraries it ships. */
interface LicensesRepository {
    suspend fun licenses(): Licenses
}
