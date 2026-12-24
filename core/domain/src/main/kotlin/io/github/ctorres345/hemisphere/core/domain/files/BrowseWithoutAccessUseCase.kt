package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.data.access.AccessChoiceRepository
import javax.inject.Inject

/**
 * "Continue without access": saves that the user goes on with only what the app can read anyway, so the
 * access screen does not ask on each launch. Throws [java.io.IOException] when it cannot be saved.
 */
class BrowseWithoutAccessUseCase
    @Inject
    constructor(
        private val choice: AccessChoiceRepository,
    ) {
        suspend operator fun invoke() = choice.saveBrowsesWithoutAccess()
    }
