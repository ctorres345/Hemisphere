package io.github.ctorres345.hemisphere.core.domain.ftp

import io.github.ctorres345.hemisphere.core.ftp.FtpServer
import javax.inject.Inject

/** Starts the FTP server. Only for a press by the user. [ObserveFtpSharingUseCase] tells how it went. */
class StartFtpServerUseCase
    @Inject
    constructor(
        private val server: FtpServer,
    ) {
        operator fun invoke() = server.start()
    }
