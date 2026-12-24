package io.github.ctorres345.hemisphere.core.domain.licenses

import io.github.ctorres345.hemisphere.core.data.licenses.LicensesRepository
import io.github.ctorres345.hemisphere.core.model.Licenses
import javax.inject.Inject

/** The app's license and those of the libraries it ships. */
class GetLicensesUseCase
    @Inject
    constructor(
        private val repository: LicensesRepository,
    ) {
        suspend operator fun invoke(): Licenses = repository.licenses()
    }
