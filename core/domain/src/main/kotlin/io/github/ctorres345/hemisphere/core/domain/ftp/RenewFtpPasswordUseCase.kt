package io.github.ctorres345.hemisphere.core.domain.ftp

import io.github.ctorres345.hemisphere.core.data.ftp.FtpSettingsRepository
import io.github.ctorres345.hemisphere.core.ftp.FtpServer
import javax.inject.Inject

/**
 * Makes a new password, so whoever knows the old one cannot come back. False when the server is on, which
 * must stop first. Throws [java.io.IOException] when it cannot be saved.
 */
class RenewFtpPasswordUseCase
    @Inject
    constructor(
        private val server: FtpServer,
        private val settings: FtpSettingsRepository,
    ) {
        suspend operator fun invoke(): Boolean = server.whileOff { settings.newPassword() }
    }
