package io.github.ctorres345.hemisphere.ftp

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.ctorres345.hemisphere.core.fs.IoDispatcher
import io.github.ctorres345.hemisphere.core.ftp.FtpServer
import io.github.ctorres345.hemisphere.core.model.FtpOffReason
import io.github.ctorres345.hemisphere.core.model.FtpServerState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Asks Android to start [FtpService]. A seam for tests: Robolectric never refuses a start. */
fun interface FtpServiceStarter {
    /** Throws [IllegalStateException] when Android 12+ refuses a start from the background. */
    fun start()
}

class ForegroundFtpServiceStarter
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) : FtpServiceStarter {
        override fun start() = ContextCompat.startForegroundService(context, Intent(context, FtpService::class.java))
    }

/**
 * Runs [FtpService] while the FTP server is on, and says why the server stopped when the user did not stop it. The
 * two go together: when Android refuses the service or ends it, the server stops too.
 */
@Singleton
class FtpServiceHost
    @Inject
    constructor(
        private val server: Lazy<FtpServer>,
        private val starter: FtpServiceStarter,
        private val notifications: FtpNotifications,
        @IoDispatcher dispatcher: CoroutineDispatcher,
    ) {
        /** [ended] counts the services that ended, so a server that goes on gets a new one. */
        private data class Service(
            val runs: Boolean = false,
            val ended: Int = 0,
        )

        private val scope = CoroutineScope(SupervisorJob() + dispatcher)
        private val service = MutableStateFlow(Service())

        /** Follows the server until the process ends. It never starts it. Called once, from `Application.onCreate`. */
        fun start() {
            scope.launch {
                val state = server.get().state
                launch { state.collect(::tell) }
                combine(state, service) { now, service ->
                    service.ended.takeIf { now !is FtpServerState.Off && !service.runs }
                }.distinctUntilChanged().filterNotNull().collect { startService() }
            }
        }

        private var wasOn = false

        private fun tell(state: FtpServerState) {
            when (state) {
                is FtpServerState.Off -> {
                    // A start that failed is told on the screen the user is looking at.
                    if (wasOn) notifications.showStopped(state.reason)
                    wasOn = false
                }

                FtpServerState.Starting -> {
                    notifications.showStopped(null)
                }

                is FtpServerState.On -> {
                    wasOn = true
                }
            }
        }

        fun onServiceStarted() = service.update { it.copy(runs = true) }

        fun onServiceStopped() = service.update { it.copy(runs = false, ended = it.ended + 1) }

        /**
         * Android ended the service: no server may stay on without its notification. The service counts as running
         * until the server has closed its files and ports, or the one that is ending would get a new service.
         */
        fun onServiceKilled() {
            server.get().stop(FtpOffReason.System)
            scope.launch {
                server.get().state.first { it !is FtpServerState.On }
                onServiceStopped()
            }
        }

        private fun startService() {
            try {
                starter.start()
            } catch (e: IllegalStateException) {
                Log.w("HemisphereFtp", "The app is not in front, so Android refused the FTP service", e)
                server.get().stop(FtpOffReason.System)
            }
        }
    }
