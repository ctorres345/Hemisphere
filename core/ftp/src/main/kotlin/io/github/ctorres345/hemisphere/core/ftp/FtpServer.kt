package io.github.ctorres345.hemisphere.core.ftp

import io.github.ctorres345.hemisphere.core.model.FtpOffReason
import io.github.ctorres345.hemisphere.core.model.FtpServerState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * The FTP server that shares one folder with a computer on the same network (architecture §4a, ADR 0010). It is off
 * until the user starts it: never call [start] at boot, on a timer or for another app.
 */
interface FtpServer {
    val state: StateFlow<FtpServerState>

    /**
     * Whether the device is on Wi-Fi or Ethernet, so that a computer can reach it. The first value comes when that is
     * known, after half a second at most.
     */
    val hasNetwork: Flow<Boolean>

    /**
     * Starts it with the saved settings, unless it is on already. While it is on it follows "Allow changes" only:
     * stop and start it after a new folder, port or password. [state] tells how that went: `On`, or `Off` with
     * the reason.
     */
    fun start()

    /**
     * Closes every connection and port, then [state] is `Off` with [reason]. An upload that has not ended leaves
     * nothing behind.
     */
    fun stop(reason: FtpOffReason = FtpOffReason.Stopped)
}
