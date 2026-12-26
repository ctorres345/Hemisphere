package io.github.ctorres345.hemisphere.core.data.ftp

import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FtpSettings
import kotlinx.coroutines.flow.Flow

/**
 * What the user chose for the FTP server, and its password. It belongs to one install: the folder is a path, and
 * the password's key never leaves the device, so none of it is backed up (architecture §8, ADR 0010).
 *
 * Every call that saves throws [java.io.IOException] when it cannot.
 */
interface FtpSettingsRepository {
    /** The defaults until the user changes them. A read error counts as the defaults: read only, and no folder. */
    val settings: Flow<FtpSettings>

    suspend fun setFolder(folder: FsPath)

    suspend fun setAllowsChanges(allows: Boolean)

    /** [port] is one of [FtpSettings.PORTS]. */
    suspend fun setPort(port: Int)

    /** The server's password: a random one, made the first time it is asked for. Never put it in a log. */
    suspend fun password(): String

    /** Replaces the password with a new random one. */
    suspend fun newPassword(): String
}
