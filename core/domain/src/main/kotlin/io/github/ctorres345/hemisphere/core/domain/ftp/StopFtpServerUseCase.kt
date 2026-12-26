package io.github.ctorres345.hemisphere.core.domain.ftp

import io.github.ctorres345.hemisphere.core.ftp.FtpServer
import javax.inject.Inject

class StopFtpServerUseCase
    @Inject
    constructor(
        private val server: FtpServer,
    ) {
        operator fun invoke() = server.stop()
    }
