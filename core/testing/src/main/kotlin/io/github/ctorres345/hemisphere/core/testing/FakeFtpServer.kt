package io.github.ctorres345.hemisphere.core.testing

import io.github.ctorres345.hemisphere.core.ftp.FtpServer
import io.github.ctorres345.hemisphere.core.model.FtpOffReason
import io.github.ctorres345.hemisphere.core.model.FtpServerState
import kotlinx.coroutines.flow.MutableStateFlow

/** Opens no port: [start] leaves it `Starting` until the test sets [state]. */
class FakeFtpServer : FtpServer {
    override val state = MutableStateFlow<FtpServerState>(FtpServerState.Off())

    override val hasNetwork = MutableStateFlow(true)

    /** Set it to have [stop] leave the state as it is, as while the real one closes its files. */
    var closesSlowly = false

    override fun start() {
        if (state.value is FtpServerState.Off) state.value = FtpServerState.Starting
    }

    override fun stop(reason: FtpOffReason) {
        if (state.value !is FtpServerState.Off && !closesSlowly) state.value = FtpServerState.Off(reason)
    }
}
