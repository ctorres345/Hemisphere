package io.github.ctorres345.hemisphere

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dagger.hilt.android.AndroidEntryPoint
import io.github.ctorres345.hemisphere.core.data.ftp.FtpSettingsRepository
import io.github.ctorres345.hemisphere.core.fs.IoDispatcher
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.ftp.FtpServer
import io.github.ctorres345.hemisphere.core.model.FtpServerState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Starts or stops the FTP server from adb, to check it with a real client before the app has its screen (HEM-149).
 * It shares a folder of internal storage. Open the app first: Android 12+ refuses the service while the app is in
 * the background. The answer, with the password, is the broadcast's result, so it is in no log.
 *
 * ```
 * adb shell am broadcast -a io.github.ctorres345.hemisphere.debug.FTP \
 *   -n io.github.ctorres345.hemisphere/.DebugFtpReceiver --es folder Download --ez changes true
 * adb shell am broadcast -a io.github.ctorres345.hemisphere.debug.FTP \
 *   -n io.github.ctorres345.hemisphere/.DebugFtpReceiver --ez stop true
 * ```
 */
@AndroidEntryPoint
class DebugFtpReceiver : BroadcastReceiver() {
    @Inject lateinit var server: FtpServer

    @Inject lateinit var settings: FtpSettingsRepository

    @Inject lateinit var volumes: VolumeRepository

    @Inject @IoDispatcher
    lateinit var dispatcher: CoroutineDispatcher

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val pending = goAsync()
        CoroutineScope(dispatcher).launch {
            try {
                pending.resultData = if (intent.getBooleanExtra("stop", false)) stop() else start(intent)
            } finally {
                Log.i("HemisphereFtp", "${server.state.value}")
                pending.finish()
            }
        }
    }

    private suspend fun stop(): String {
        server.stop()
        return "${server.state.first { it is FtpServerState.Off }}"
    }

    private suspend fun start(intent: Intent): String {
        val names =
            intent
                .getStringExtra("folder")
                .orEmpty()
                .split('/')
                .filter { it.isNotEmpty() }
        settings.setFolder(names.fold(volumes.homeFolder()) { folder, name -> folder.child(name) })
        settings.setAllowsChanges(intent.getBooleanExtra("changes", false))
        server.start()
        val state = server.state.first { it !is FtpServerState.Starting }
        return "$state password=${settings.password()}"
    }
}
