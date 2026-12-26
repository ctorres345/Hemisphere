package io.github.ctorres345.hemisphere.core.domain.ftp

import io.github.ctorres345.hemisphere.core.ftp.FtpServer
import io.github.ctorres345.hemisphere.core.model.FtpServerState

/** Runs [change] only while the server is off, since one that is on would go on with the old value: false then. */
internal suspend fun FtpServer.whileOff(change: suspend () -> Unit): Boolean {
    val isOff = state.value is FtpServerState.Off
    if (isOff) change()
    return isOff
}
