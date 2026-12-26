package io.github.ctorres345.hemisphere.core.domain.ftp

import io.github.ctorres345.hemisphere.core.data.ftp.FtpSettingsRepository
import javax.inject.Inject

/**
 * The FTP server's password, to show or copy when the user asks for it. Never put it in a log. Throws
 * [java.io.IOException] when it cannot be read.
 */
class GetFtpPasswordUseCase
    @Inject
    constructor(
        private val settings: FtpSettingsRepository,
    ) {
        suspend operator fun invoke(): String = settings.password()
    }
