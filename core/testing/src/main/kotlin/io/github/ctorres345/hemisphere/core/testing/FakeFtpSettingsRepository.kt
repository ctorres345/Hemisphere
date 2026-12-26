package io.github.ctorres345.hemisphere.core.testing

import io.github.ctorres345.hemisphere.core.data.ftp.FtpSettingsRepository
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FtpSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.io.IOException

/** The FTP server's settings in memory. Passwords are `password-1`, `password-2`, and so on. */
class FakeFtpSettingsRepository(
    initial: FtpSettings = FtpSettings(),
) : FtpSettingsRepository {
    override val settings = MutableStateFlow(initial)

    /** While true every call that saves fails, as on a full disk, and so does reading the password. */
    var fails = false

    private var passwords = 1

    override suspend fun setFolder(folder: FsPath) = write { it.copy(folder = folder) }

    override suspend fun setAllowsChanges(allows: Boolean) = write { it.copy(allowsChanges = allows) }

    override suspend fun setPort(port: Int) = write { it.copy(port = port) }

    override suspend fun password(): String {
        if (fails) throw IOException("the Keystore does not work")
        return "password-$passwords"
    }

    override suspend fun newPassword(): String {
        write { it }
        passwords++
        return password()
    }

    private fun write(change: (FtpSettings) -> FtpSettings) {
        if (fails) throw IOException("No space left on device")
        settings.update(change)
    }
}
