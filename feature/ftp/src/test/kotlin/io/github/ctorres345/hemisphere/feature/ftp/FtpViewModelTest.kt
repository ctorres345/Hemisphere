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
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FtpOffReason
import io.github.ctorres345.hemisphere.core.model.FtpServerState
import io.github.ctorres345.hemisphere.core.testing.FakeFolderViewRepository
import io.github.ctorres345.hemisphere.core.testing.FakeFtpServer
import io.github.ctorres345.hemisphere.core.testing.FakeFtpSettingsRepository
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import io.github.ctorres345.hemisphere.core.testing.FakeSettingsRepository
import io.github.ctorres345.hemisphere.core.testing.MainDispatcherRule
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Real use cases over fakes. No mocks. */
class FtpViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val fakes = FtpFakes()
    private val server = fakes.server
    private val ftp = fakes.settings
    private val provider = fakes.provider
    private val root = FsPath.root(FakeVolumeRepository.TEST_VOLUME)
    private val on = FtpServerState.On("192.168.1.20", 2121)

    private fun viewModel() = fakes.viewModel(main.dispatcher)

    private fun FtpViewModel.server() = state.value.sharing?.server

    @Test
    fun `Start and Stop follow the server, also when something else stops it`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            assertEquals("never by itself", FtpServerState.Off(), viewModel.server())

            viewModel.onIntent(FtpIntent.Start)
            assertEquals(FtpServerState.Starting, viewModel.server())
            server.state.value = on
            assertEquals(on, viewModel.server())

            // As the notification's Stop button does.
            server.stop()
            assertEquals(FtpServerState.Off(FtpOffReason.Stopped), viewModel.server())

            server.state.value = on
            viewModel.onIntent(FtpIntent.Stop)
            assertEquals(FtpServerState.Off(FtpOffReason.Stopped), viewModel.server())
        }

    @Test
    fun `changes are not allowed until the user says so`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            assertFalse(checkNotNull(viewModel.state.value.sharing).settings.allowsChanges)

            viewModel.onIntent(FtpIntent.AllowChanges(true))

            assertTrue(checkNotNull(viewModel.state.value.sharing).settings.allowsChanges)
        }

    @Test
    fun `the password is read only when asked for`() =
        runTest(main.dispatcher) {
            server.state.value = on
            val viewModel = viewModel()
            assertNull(viewModel.state.value.password)

            viewModel.onIntent(FtpIntent.ShowPassword(true))
            assertEquals(
                "password-1",
                viewModel.state.value.password
                    ?.text,
            )

            viewModel.onIntent(FtpIntent.ShowPassword(false))
            viewModel.onIntent(FtpIntent.CopyPassword)
            assertNull(viewModel.state.value.password)
            assertEquals(
                "password-1",
                viewModel.state.value.copying
                    ?.text,
            )

            viewModel.onIntent(FtpIntent.Copied(told = false))
            assertNull(viewModel.state.value.copying)
            assertEquals(
                FtpMessage.Kind.Copied,
                viewModel.state.value.message
                    ?.kind,
            )
        }

    @Test
    fun `a password that cannot be read is told`() =
        runTest(main.dispatcher) {
            server.state.value = on
            ftp.fails = true
            val viewModel = viewModel()

            viewModel.onIntent(FtpIntent.ShowPassword(true))

            assertNull(viewModel.state.value.password)
            assertEquals(
                FtpMessage.Kind.NoPassword,
                viewModel.state.value.message
                    ?.kind,
            )
        }

    @Test
    fun `a new password and port are saved while it is off`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()

            viewModel.onIntent(FtpIntent.PortChosen(2222))
            assertNull(viewModel.state.value.message)
            viewModel.onIntent(FtpIntent.NewPassword)
            assertEquals(
                FtpMessage.Kind.NewPassword,
                viewModel.state.value.message
                    ?.kind,
            )
            assertEquals("password-2", ftp.password())
            assertEquals(2222, ftp.settings.value.port)

            server.state.value = on
            viewModel.onIntent(FtpIntent.NewPassword)
            assertEquals(
                FtpMessage.Kind.StopFirst,
                viewModel.state.value.message
                    ?.kind,
            )
            assertEquals("password-2", ftp.password())
        }

    @Test
    fun `a change that cannot be saved is told`() =
        runTest(main.dispatcher) {
            ftp.fails = true
            val viewModel = viewModel()

            listOf(
                FtpIntent.AllowChanges(true),
                FtpIntent.PortChosen(2222),
                FtpIntent.NewPassword,
            ).forEachIndexed { i, intent ->
                viewModel.onIntent(intent)
                assertEquals(FtpMessage(i + 1, FtpMessage.Kind.NotSaved), viewModel.state.value.message)
            }
        }

    @Test
    fun `the picker goes down to a folder and back up`() =
        runTest(main.dispatcher) {
            provider.addFolder(root.child("ROMs"))
            provider.addFolder(root.child("ROMs").child("GBA"))
            val viewModel = viewModel()

            fun pick(intent: PickerIntent) {
                viewModel.onIntent(FtpIntent.Picker(intent))
                advanceUntilIdle()
            }
            viewModel.onIntent(FtpIntent.PickFolder)
            advanceUntilIdle()
            assertEquals(
                listOf("Test volume"),
                viewModel.state.value.picker
                    ?.places
                    ?.map { it.volume.label },
            )

            pick(PickerIntent.Open(root))
            assertEquals(
                listOf("ROMs"),
                viewModel.state.value.picker
                    ?.folders
                    ?.map { it.name },
            )
            pick(PickerIntent.Open(root.child("ROMs")))
            assertEquals(
                listOf("GBA"),
                viewModel.state.value.picker
                    ?.folders
                    ?.map { it.name },
            )
            pick(PickerIntent.Up)
            pick(PickerIntent.Up)
            assertNull(
                viewModel.state.value.picker
                    ?.folder,
            )
            pick(PickerIntent.Up)
            assertNull(viewModel.state.value.picker)

            viewModel.onIntent(FtpIntent.PickFolder)
            pick(PickerIntent.Open(root.child("ROMs")))
            pick(PickerIntent.Choose)
            assertNull(viewModel.state.value.picker)
            assertEquals(root.child("ROMs"), ftp.settings.value.folder)
        }
}
