package io.github.ctorres345.hemisphere.feature.ftp

import io.github.ctorres345.hemisphere.core.domain.files.ObserveFolderUseCase
import io.github.ctorres345.hemisphere.core.domain.files.ObservePlacesUseCase
import io.github.ctorres345.hemisphere.core.domain.files.ObserveVolumesUseCase
import io.github.ctorres345.hemisphere.core.domain.ftp.GetFtpPasswordUseCase
import io.github.ctorres345.hemisphere.core.domain.ftp.ObserveFtpSharingUseCase
import io.github.ctorres345.hemisphere.core.domain.ftp.RenewFtpPasswordUseCase
import io.github.ctorres345.hemisphere.core.domain.ftp.SetFtpChangesAllowedUseCase
import io.github.ctorres345.hemisphere.core.domain.ftp.SetFtpFolderUseCase
import io.github.ctorres345.hemisphere.core.domain.ftp.SetFtpPortUseCase
import io.github.ctorres345.hemisphere.core.domain.ftp.StartFtpServerUseCase
import io.github.ctorres345.hemisphere.core.domain.ftp.StopFtpServerUseCase
import io.github.ctorres345.hemisphere.core.domain.settings.ObserveSettingsUseCase
import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.testing.FakeFolderViewRepository
import io.github.ctorres345.hemisphere.core.testing.FakeFtpServer
import io.github.ctorres345.hemisphere.core.testing.FakeFtpSettingsRepository
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import io.github.ctorres345.hemisphere.core.testing.FakeSettingsRepository
import kotlinx.coroutines.CoroutineDispatcher

/** What the ViewModel works with: real use cases over fakes. */
internal class FtpFakes {
    val server = FakeFtpServer()
    val settings = FakeFtpSettingsRepository()
    val provider = InMemoryProvider()
    val volumes = FakeVolumeRepository(provider)

    fun viewModel(dispatcher: CoroutineDispatcher) =
        FtpViewModel(
            ObserveFtpSharingUseCase(server, settings, ObserveVolumesUseCase(volumes)),
            ObserveSettingsUseCase(FakeSettingsRepository()),
            StartFtpServerUseCase(server),
            StopFtpServerUseCase(server),
            GetFtpPasswordUseCase(settings),
            RenewFtpPasswordUseCase(server, settings),
            SetFtpChangesAllowedUseCase(settings),
            SetFtpPortUseCase(server, settings),
            SetFtpFolderUseCase(server, settings),
            ObservePlacesUseCase(ObserveVolumesUseCase(volumes), volumes),
            ObserveFolderUseCase(
                volumes,
                FakeFolderViewRepository(),
                FakeJobQueue(),
                FakeSettingsRepository(),
                dispatcher,
            ),
        )
}
