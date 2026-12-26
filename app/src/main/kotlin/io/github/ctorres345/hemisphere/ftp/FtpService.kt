package io.github.ctorres345.hemisphere.ftp

import android.annotation.SuppressLint
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.getSystemService
import dagger.hilt.android.AndroidEntryPoint
import io.github.ctorres345.hemisphere.core.ftp.FtpServer
import io.github.ctorres345.hemisphere.core.model.FtpOffReason
import io.github.ctorres345.hemisphere.core.model.FtpServerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Keeps the app, the CPU and the Wi-Fi awake while the FTP server is on, and shows that in a notification with a
 * Stop button. It holds no server logic: [FtpServiceHost] starts it, and it stops itself when the server is off.
 * Android never restarts it, so the server never comes back by itself. It is a `specialUse` service: a `dataSync`
 * one is ended after 6 hours a day, in the middle of a copy (ADR 0010).
 */
@AndroidEntryPoint
class FtpService : Service() {
    @Inject lateinit var server: FtpServer

    @Inject lateinit var host: FtpServiceHost

    @Inject lateinit var notifications: FtpNotifications

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching: Job? = null
    private var lastStartId = 0

    /** The server is off, so this ends on purpose. */
    private var isDone = false

    private val wakeLock by lazy {
        checkNotNull(getSystemService<PowerManager>())
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Hemisphere:ftp")
            .apply { setReferenceCounted(false) }
    }

    /** Without it the Wi-Fi sleeps with the screen, and a copy crawls. Null on a device that has no Wi-Fi. */
    private val wifiLock by lazy {
        @Suppress("DEPRECATION") // The mode that replaces it works only while the screen is on.
        applicationContext
            .getSystemService<WifiManager>()
            ?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "Hemisphere:ftp")
            ?.apply { setReferenceCounted(false) }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        lastStartId = startId
        if (intent?.action == STOP) {
            server.stop()
            // A button left from before the app was closed: nothing watches the server.
            if (watching == null) stopSelf(startId)
        } else if (enterForeground()) {
            host.onServiceStarted()
            isDone = server.state.value is FtpServerState.Off
            if (watching?.isActive != true) watching = scope.launch { watch() }
        }
        // This command came after the server went off, so watch() ended the service too early for Android to do it.
        if (server.state.value is FtpServerState.Off) stopSelf(startId)
        return START_NOT_STICKY
    }

    /** False when Android refuses. */
    @SuppressLint("InlinedApi") // ServiceCompat leaves the type out where Android does not know it.
    private fun enterForeground(): Boolean =
        try {
            ServiceCompat.startForeground(
                this,
                FtpNotifications.ONGOING_ID,
                notifications.ongoing(server.state.value),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
            true
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Android refused to run the FTP service", e)
            server.stop(FtpOffReason.System)
            stopSelf()
            false
        }

    @SuppressLint("WakelockTimeout") // The server ends by itself when nobody uses it, and this with it.
    private suspend fun watch() {
        server.state.collect { state ->
            if (state is FtpServerState.Off) {
                isDone = true
                letSleep()
                // With the id, so a start that arrived meanwhile keeps the service.
                stopSelf(lastStartId)
            } else {
                wakeLock.acquire()
                wifiLock?.acquire()
                notifications.update(state)
            }
        }
    }

    private fun letSleep() {
        if (wakeLock.isHeld) wakeLock.release()
        wifiLock?.run { if (isHeld) release() }
    }

    override fun onDestroy() {
        scope.cancel()
        letSleep()
        if (isDone) host.onServiceStopped() else host.onServiceKilled()
        super.onDestroy()
    }

    companion object {
        /** The notification's Stop button. */
        const val STOP = "io.github.ctorres345.hemisphere.ftp.STOP"
        private const val TAG = "HemisphereFtp"
    }
}
