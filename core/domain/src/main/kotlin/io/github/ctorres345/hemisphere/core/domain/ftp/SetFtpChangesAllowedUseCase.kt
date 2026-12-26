package io.github.ctorres345.hemisphere.core.domain.ftp

import io.github.ctorres345.hemisphere.core.data.ftp.FtpSettingsRepository
import javax.inject.Inject

/** "Allow changes". A server that is on follows it at once. Throws [java.io.IOException] when it cannot be saved. */
class SetFtpChangesAllowedUseCase
    @Inject
    constructor(
        private val settings: FtpSettingsRepository,
    ) {
        suspend operator fun invoke(allowed: Boolean) = settings.setAllowsChanges(allowed)
    }
