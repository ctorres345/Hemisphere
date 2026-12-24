package io.github.ctorres345.hemisphere.feature.browser.access

import io.github.ctorres345.hemisphere.core.domain.files.BrowseWithoutAccessUseCase
import io.github.ctorres345.hemisphere.core.domain.files.LimitedBrowsing
import io.github.ctorres345.hemisphere.core.domain.files.ObserveLimitedBrowsingUseCase
import io.github.ctorres345.hemisphere.core.domain.files.ObserveStorageAccessUseCase
import io.github.ctorres345.hemisphere.core.domain.files.PickFolderUseCase
import io.github.ctorres345.hemisphere.core.domain.files.RecordStoragePermissionResultUseCase
import io.github.ctorres345.hemisphere.core.fs.GrantRequest
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.model.StorageAccessState
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.root
import io.github.ctorres345.hemisphere.core.testing.FakeAccessChoiceRepository
import io.github.ctorres345.hemisphere.core.testing.FakeGrantRequests
import io.github.ctorres345.hemisphere.core.testing.FakeStorageAccess
import io.github.ctorres345.hemisphere.core.testing.MainDispatcherRule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Real use cases over a fake storage access: send intents, read the state. No mocks. */
class AccessViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val requests = FakeGrantRequests()
    private val volumes = FakeVolumeRepository()
    private val choice = FakeAccessChoiceRepository()
    private val card = Volume(VolumeId("1234-ABCD"), "SD card", Volume.Kind.SdCard)

    private fun viewModel(
        access: FakeStorageAccess,
        volumes: VolumeRepository = this.volumes,
    ) = AccessViewModel(
        ObserveStorageAccessUseCase(access),
        ObserveLimitedBrowsingUseCase(volumes, choice),
        RecordStoragePermissionResultUseCase(access),
        PickFolderUseCase(requests),
        BrowseWithoutAccessUseCase(choice),
    )

    @Test
    fun `denied access shows the access screen state`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel(FakeStorageAccess(StorageAccessState.Denied))

            assertEquals(
                AccessUiState(StorageAccessState.Denied, limited = LimitedBrowsing.Unavailable),
                viewModel.state.value,
            )
        }

    @Test
    fun `Grant while denied asks for the grant flow`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel(FakeStorageAccess(StorageAccessState.Denied))

            viewModel.onIntent(AccessIntent.GrantClicked)

            assertEquals(AccessLaunch.Grant, viewModel.state.value.launch)
            viewModel.onIntent(AccessIntent.LaunchHandled)
            assertEquals(null, viewModel.state.value.launch)
        }

    @Test
    fun `Grant while access needs settings opens the app settings`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel(FakeStorageAccess(StorageAccessState.NeedsSettings))

            viewModel.onIntent(AccessIntent.GrantClicked)

            assertEquals(StorageAccessState.NeedsSettings, viewModel.state.value.access)
            assertEquals(AccessLaunch.AppSettings, viewModel.state.value.launch)
        }

    @Test
    fun `a second denial the system will not ask about again needs settings`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel(FakeStorageAccess(StorageAccessState.Denied))

            viewModel.onIntent(AccessIntent.PermissionResult(granted = false, canAskAgain = true))
            assertEquals(StorageAccessState.Denied, viewModel.state.value.access)
            viewModel.onIntent(AccessIntent.PermissionResult(granted = false, canAskAgain = false))

            assertEquals(StorageAccessState.NeedsSettings, viewModel.state.value.access)
        }

    @Test
    fun `granted access shows the browser, and a later revoke shows the access screen again`() =
        runTest(main.dispatcher) {
            val access = FakeStorageAccess(StorageAccessState.Granted)
            val viewModel = viewModel(access)
            assertEquals(StorageAccessState.Granted, viewModel.state.value.access)

            access.set(StorageAccessState.Denied)

            assertEquals(StorageAccessState.Denied, viewModel.state.value.access)
        }

    @Test
    fun `Pick a folder asks for the tree picker and changes no state`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel(FakeStorageAccess(StorageAccessState.Denied))
            val before = viewModel.state.value

            viewModel.onIntent(AccessIntent.PickFolderClicked)

            assertEquals(listOf(GrantRequest.PickFolder), requests.sent)
            assertEquals(before, viewModel.state.value)
        }

    @Test
    fun `a browsable granted folder lets the app past the access screen`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel(FakeStorageAccess(StorageAccessState.Denied))
            assertEquals(false, viewModel.state.value.canBrowse)

            val folder = Volume(VolumeId("content://tree"), "Notes", Volume.Kind.GrantedFolder)
            volumes.mount(folder.copy(pickedFolder = folder.root()), InMemoryProvider())

            assertEquals(true, viewModel.state.value.canBrowse)
            assertEquals(StorageAccessState.Denied, viewModel.state.value.access)
        }

    @Test
    fun `a card that is readable with no permission keeps the access screen until the user goes on without access`() =
        runTest(main.dispatcher) {
            volumes.mount(card, InMemoryProvider())
            val viewModel = viewModel(FakeStorageAccess(StorageAccessState.Denied))
            assertEquals(LimitedBrowsing.Offered, viewModel.state.value.limited)
            assertEquals(false, viewModel.state.value.canBrowse)

            viewModel.onIntent(AccessIntent.ContinueClicked)
            assertEquals(true, viewModel.state.value.canBrowse)

            val nextLaunch = viewModel(FakeStorageAccess(StorageAccessState.Denied))
            assertEquals(true, nextLaunch.state.value.canBrowse)
        }

    @Test
    fun `what can be browsed is unknown until the volumes are read, and a card that hangs ends the wait`() =
        runTest(main.dispatcher) {
            val hanging =
                object : VolumeRepository by volumes {
                    override fun observeVolumes(): Flow<List<Volume>> = emptyFlow()
                }
            val viewModel = viewModel(FakeStorageAccess(StorageAccessState.Denied), hanging)
            assertEquals(null, viewModel.state.value.canBrowse)

            advanceTimeBy(3_000)
            assertEquals(false, viewModel.state.value.canBrowse)
        }

    @Test
    fun `a choice that cannot be saved keeps the access screen`() =
        runTest(main.dispatcher) {
            volumes.mount(card, InMemoryProvider())
            choice.failWrites = true
            val viewModel = viewModel(FakeStorageAccess(StorageAccessState.Denied))

            viewModel.onIntent(AccessIntent.ContinueClicked)

            assertEquals(LimitedBrowsing.Offered, viewModel.state.value.limited)
        }
}
