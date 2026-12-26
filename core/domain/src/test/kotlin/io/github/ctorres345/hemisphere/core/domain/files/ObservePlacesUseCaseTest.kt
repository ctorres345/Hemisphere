package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.AppHomeVolume
import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ObservePlacesUseCaseTest {
    private val card = Volume(VolumeId("1234-ABCD"), "SD card", Volume.Kind.SdCard)
    private val cardProvider = InMemoryProvider().apply { setCapacity(card.id, 100) }
    private val repository = FakeVolumeRepository()
    private val observe = ObservePlacesUseCase(ObserveVolumesUseCase(repository), repository)

    private fun TestScope.collectEmissions(refresh: Flow<Unit> = emptyFlow()): List<List<Place>> {
        val seen = mutableListOf<List<Place>>()
        backgroundScope.launch(
            UnconfinedTestDispatcher(testScheduler),
        ) { observe(refresh).collect { seen += it.places } }
        return seen
    }

    private fun List<Place>.ids() = map { it.volume.id }

    private fun List<Place>.cardFree() = first { it.volume.id == card.id }.freeBytes

    @Test
    fun `a slow card is listed before its free space is known`() =
        runTest {
            repository.mount(card, cardProvider)
            val stall = cardProvider.stallNext(FsCall.FreeSpace)
            val seen = collectEmissions()

            assertEquals(listOf(null), seen.map { it.cardFree() })

            stall.release()
            runCurrent()
            assertEquals(listOf(null, 100L), seen.map { it.cardFree() })
        }

    @Test
    fun `a slow card does not hold back another card's free space`() =
        runTest {
            val usb = Volume(VolumeId("usb"), "USB drive", Volume.Kind.Usb)
            repository.mount(card, cardProvider)
            repository.mount(usb, InMemoryProvider().apply { setCapacity(usb.id, 70) })
            cardProvider.stallNext(FsCall.FreeSpace)

            val places = collectEmissions().last()

            assertEquals(null, places.cardFree())
            assertEquals(70L, places.first { it.volume.id == usb.id }.freeBytes)
        }

    @Test
    fun `a card that hangs and cannot be cancelled holds back neither a new drive nor its own removal`() =
        runTest {
            val hung = CompletableDeferred<Unit>()
            val stuck =
                object : FileSystemProvider by cardProvider {
                    override suspend fun freeSpace(volume: VolumeId): FsResult<Long?> =
                        withContext(NonCancellable) {
                            hung.await()
                            cardProvider.freeSpace(volume)
                        }
                }
            val usb = Volume(VolumeId("usb"), "USB drive", Volume.Kind.Usb)
            val usbProvider = InMemoryProvider().apply { setCapacity(usb.id, 70) }
            repository.mount(card, stuck)
            val seen = collectEmissions()

            repository.mount(usb, usbProvider)
            runCurrent()
            assertEquals(70L, seen.last().last().freeBytes)

            repository.unmount(usb.id)
            repository.unmount(card.id)
            runCurrent()

            assertEquals(listOf(FakeVolumeRepository.TEST_VOLUME), seen.last().ids())
            hung.complete(Unit)
        }

    @Test
    fun `a refresh reads the free space again, and keeps the old value until then`() =
        runTest {
            repository.mount(card, cardProvider)
            val refresh = MutableSharedFlow<Unit>()
            val seen = collectEmissions(refresh)

            cardProvider.setCapacity(card.id, 40)
            refresh.emit(Unit)
            runCurrent()

            assertEquals(listOf(null, 100L, 40L), seen.map { it.cardFree() })
        }

    @Test
    fun `a card appears when mounted and goes when removed`() =
        runTest {
            val seen = collectEmissions()
            assertEquals(listOf(FakeVolumeRepository.TEST_VOLUME), seen.last().ids())

            repository.mount(card, cardProvider)
            runCurrent()
            assertEquals(listOf(FakeVolumeRepository.TEST_VOLUME, card.id), seen.last().ids())
            assertEquals(100L, seen.last().cardFree())

            repository.unmount(card.id)
            runCurrent()
            assertEquals(listOf(FakeVolumeRepository.TEST_VOLUME), seen.last().ids())
        }

    @Test
    fun `at start the volumes known so far are places, and the list is settled once the cards are known`() =
        runTest {
            val cardsKnown = repository.startWithoutCards()
            val seen = mutableListOf<Pair<List<VolumeId>, Boolean>>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                observe().collect { seen += it.places.ids() to it.settled }
            }
            val own = listOf(FakeVolumeRepository.TEST_VOLUME)

            assertEquals(listOf(own to false), seen)
            repository.mount(card, cardProvider)
            cardsKnown.complete(Unit)
            runCurrent()

            assertEquals(own + card.id to true, seen.last())
        }

    @Test
    fun `the app's own folder is not a place`() =
        runTest {
            repository.mount(Volume(AppHomeVolume, "App files", Volume.Kind.Internal), InMemoryProvider())

            assertEquals(listOf(FakeVolumeRepository.TEST_VOLUME), collectEmissions().last().ids())
        }
}
