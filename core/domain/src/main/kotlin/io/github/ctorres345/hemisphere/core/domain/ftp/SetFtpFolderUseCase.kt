package io.github.ctorres345.hemisphere.core.domain.ftp

import io.github.ctorres345.hemisphere.core.data.ftp.FtpSettingsRepository
import io.github.ctorres345.hemisphere.core.ftp.FtpServer
import io.github.ctorres345.hemisphere.core.model.FsPath
import javax.inject.Inject

/**
 * Chooses the folder the FTP server shares. False when the server is on, which
 * must stop first. Throws [java.io.IOException] when it cannot be saved.
 */
class SetFtpFolderUseCase
    @Inject
    constructor(
        private val server: FtpServer,
        private val settings: FtpSettingsRepository,
    ) {
        suspend operator fun invoke(folder: FsPath): Boolean = server.whileOff { settings.setFolder(folder) }
    }
