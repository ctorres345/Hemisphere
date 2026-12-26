package io.github.ctorres345.hemisphere.core.domain.ftp

import io.github.ctorres345.hemisphere.core.data.ftp.FtpSettingsRepository
import io.github.ctorres345.hemisphere.core.domain.files.ObserveVolumesUseCase
import io.github.ctorres345.hemisphere.core.fs.locate
import io.github.ctorres345.hemisphere.core.ftp.FtpServer
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FtpServerState
import io.github.ctorres345.hemisphere.core.model.FtpSettings
import io.github.ctorres345.hemisphere.core.model.Volume
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import javax.inject.Inject

/**
 * The FTP server and what the user chose for it. [hasNetwork] is whether a computer can reach this device now, null
 * until that is known. [folder] is null until the user picks one.
 */
data class FtpSharing(
    val server: FtpServerState = FtpServerState.Off(),
    val settings: FtpSettings = FtpSettings(),
    val hasNetwork: Boolean? = null,
    val folder: SharedFolderName? = null,
)

/**
 * The shared folder as the user knows it: the storage it is on, then the folders down to it. [volume] is null while
 * that storage is not there, as when its card is out.
 */
data class SharedFolderName(
    val volume: String?,
    val folders: List<String>,
)

/** Streams the FTP server's real state, also when it stops by itself or from its notification. */
class ObserveFtpSharingUseCase
    @Inject
    constructor(
        private val server: FtpServer,
        private val settings: FtpSettingsRepository,
        private val observeVolumes: ObserveVolumesUseCase,
    ) {
        operator fun invoke(): Flow<FtpSharing> =
            combine(
                server.state,
                settings.settings,
                server.hasNetwork.map<Boolean, Boolean?> { it }.onStart { emit(null) },
                observeVolumes(),
            ) { state, settings, hasNetwork, volumes ->
                FtpSharing(state, settings, hasNetwork, settings.folder?.let { nameOf(it, volumes) })
            }.distinctUntilChanged()

        private fun nameOf(
            folder: FsPath,
            volumes: List<Volume>,
        ): SharedFolderName {
            val found = volumes.locate(folder)
            val volume = volumes.firstOrNull { it.id == found.volume && !it.away }
            return SharedFolderName(volume?.label, found.segments)
        }
    }
