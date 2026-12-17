package io.github.ctorres345.hemisphere

import io.github.ctorres345.hemisphere.core.domain.files.ObserveStorageAccessUseCase
import io.github.ctorres345.hemisphere.core.domain.files.ObserveVolumesUseCase
import io.github.ctorres345.hemisphere.core.fs.GrantRequest
import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.model.StorageAccessState
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.testing.FakeGrantRequests
import io.github.ctorres345.hemisphere.core.testing.FakeStorageAccess
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RootGrantPromptsTest {
    private val volumes = FakeVolumeRepository()
    private val access = FakeStorageAccess(StorageAccessState.Granted)
    private val requests = FakeGrantRequests()
    private val prompts =
        RootGrantPrompts(ObserveVolumesUseCase(volumes), ObserveStorageAccessUseCase(access), requests)
    private val card = Volume(VolumeId("1234-ABCD"), "SD card", Volume.Kind.SdCard, access = Volume.Access.NeedsGrant)

    @Test
    fun `a card that needs a grant is asked for once per mount`() =
        runTest {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { prompts.run() }

            volumes.mount(card, InMemoryProvider())
            volumes.mount(card.copy(label = "Renamed"), InMemoryProvider())
            volumes.unmount(card.id)
            volumes.mount(card, InMemoryProvider())

            assertEquals(List(2) { GrantRequest.VolumeRoot(card.id) }, requests.sent)
        }

    @Test
    fun `a read-only card on Android 8 to 10 is asked for its root too`() =
        runTest {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { prompts.run() }

            volumes.mount(card.copy(access = Volume.Access.ReadOnly), InMemoryProvider())

            assertEquals(listOf(GrantRequest.VolumeRoot(card.id)), requests.sent)
        }

    @Test
    fun `nothing is asked while storage access is denied, and a ready card or a folder is never asked`() =
        runTest {
            access.set(StorageAccessState.Denied)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { prompts.run() }

            volumes.mount(card, InMemoryProvider())
            assertEquals(emptyList<GrantRequest>(), requests.sent)

            volumes.mount(card.copy(access = Volume.Access.Ready), InMemoryProvider())
            volumes.mount(
                Volume(VolumeId("content://t"), "F", Volume.Kind.GrantedFolder, access = Volume.Access.NeedsGrant),
                InMemoryProvider(),
            )
            access.set(StorageAccessState.Granted)
            assertEquals(emptyList<GrantRequest>(), requests.sent)
        }

    @Test
    fun `a card whose grant is revoked is asked for again`() =
        runTest {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { prompts.run() }

            volumes.mount(card, InMemoryProvider())
            volumes.mount(card.copy(access = Volume.Access.Ready), InMemoryProvider())
            volumes.mount(card, InMemoryProvider())

            assertEquals(List(2) { GrantRequest.VolumeRoot(card.id) }, requests.sent)
        }
}
