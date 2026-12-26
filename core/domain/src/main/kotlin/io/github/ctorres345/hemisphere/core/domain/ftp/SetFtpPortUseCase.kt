package io.github.ctorres345.hemisphere.core.domain.ftp

import io.github.ctorres345.hemisphere.core.data.ftp.FtpSettingsRepository
import io.github.ctorres345.hemisphere.core.ftp.FtpServer
import io.github.ctorres345.hemisphere.core.model.FtpSettings
import javax.inject.Inject

/**
 * Chooses the port the FTP server tries first, one of [FtpSettings.PORTS]. False when the server is on, which
 * must stop first. Throws [java.io.IOException] when it cannot be saved.
 */
class SetFtpPortUseCase
    @Inject
    constructor(
        private val server: FtpServer,
        private val settings: FtpSettingsRepository,
    ) {
        suspend operator fun invoke(port: Int): Boolean = server.whileOff { settings.setPort(port) }
    }
