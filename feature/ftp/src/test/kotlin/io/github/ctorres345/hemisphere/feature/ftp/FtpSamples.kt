package io.github.ctorres345.hemisphere.feature.ftp

import io.github.ctorres345.hemisphere.core.domain.files.Place
import io.github.ctorres345.hemisphere.core.domain.ftp.FtpSharing
import io.github.ctorres345.hemisphere.core.domain.ftp.SharedFolderName
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FtpOffReason
import io.github.ctorres345.hemisphere.core.model.FtpServerState
import io.github.ctorres345.hemisphere.core.model.FtpSettings
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.Settings
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.root

/** What the screen shows in the tests. */
internal object FtpSamples {
    private val internal = Volume(VolumeId("internal"), "Internal storage", Volume.Kind.Internal)
    private val card = Volume(VolumeId("card"), "SD card", Volume.Kind.SdCard)
    private val folder = card.root().child("ROMs")

    val on = FtpServerState.On("192.168.1.20", 2121, listOf("192.168.1.30"))

    val off =
        FtpUiState(
            sharing =
                FtpSharing(
                    settings = FtpSettings(folder = folder),
                    hasNetwork = true,
                    folder = SharedFolderName("SD card", listOf("ROMs")),
                ),
            settings = Settings.DEFAULT,
        )
    val sharing = off.with { copy(server = on) }
    val noWifi = off.with { copy(server = FtpServerState.Off(FtpOffReason.NetworkGone), hasNetwork = false) }
    val picking =
        off.copy(
            picker =
                FolderPicker(
                    places = listOf(Place(internal), Place(card)),
                    folder = card.root(),
                    listing =
                        Listing(
                            listOf("Movies", "Music", "ROMs").map { Entry(it, Entry.Kind.Folder) },
                            complete = true,
                        ),
                ),
        )

    fun FtpUiState.with(change: FtpSharing.() -> FtpSharing) = copy(sharing = sharing?.change())
}
