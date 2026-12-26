package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.root
import io.github.ctorres345.hemisphere.core.testing.FakeFolderViewRepository
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import io.github.ctorres345.hemisphere.core.testing.FakeSettingsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** HEM-124: a folder on a card that drops out and comes back. */
@OptIn(ExperimentalCoroutinesApi::class) // advanceUntilIdle
class ObserveFolderVolumeTest {
    private val dispatcher = StandardTestDispatcher()
    private val settings = FakeSettingsRepository()
    private val card = Volume(VolumeId("1234-ABCD"), "SD card", Volume.Kind.SdCard)
    private val roms = card.root().child("ROMs")
    private val provider =
        InMemoryProvider().apply {
            addFolder(card.root(), folder("ROMs"))
            addFolder(roms, file("a.gba"))
        }
    private val volumes = FakeVolumeRepository().apply { mount(card, provider) }
    private val resumed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val seen = mutableListOf<Listing>()

    private fun test(block: suspend TestScope.() -> Unit) =
        runTest(dispatcher) {
            val useCase =
                ObserveFolderUseCase(volumes, FakeFolderViewRepository(), FakeJobQueue(), settings, dispatcher)
            val job = launch { useCase(roms, resumed).collect { seen += it } }
            advanceUntilIdle()
            assertEquals(listOf("a.gba"), names())
            block()
            job.cancel()
        }

    private fun names() = seen.last().entries.map { it.name }

    @Test
    fun `with the card out the storage is not available, and it is read again each time it is back`() =
        test {
            repeat(3) { round ->
                volumes.unmount(card.id)
                advanceUntilIdle()
                assertEquals(FsError.VolumeUnavailable, seen.last().error)
                assertEquals(emptyList<String>(), names())

                provider.putFile(roms.child("new$round.gba"), byteArrayOf())
                volumes.mount(card, provider)
                advanceUntilIdle()
                assertEquals(null, seen.last().error)
                assertEquals(2 + round, names().size)
            }
        }

    @Test
    fun `a read that fails before the card is reported out does not stay`() =
        test {
            provider.failNext(roms, FsError.NotFound)
            provider.putFile(roms.child("b.gba"), byteArrayOf())
            advanceUntilIdle()
            assertEquals(FsError.NotFound, seen.last().error)

            volumes.unmount(card.id)
            advanceUntilIdle()

            assertEquals(FsError.VolumeUnavailable, seen.last().error)
        }

    @Test
    fun `a card that is reported back a moment before it can be read is read again`() =
        test {
            volumes.unmount(card.id)
            advanceUntilIdle()
            provider.failNext(FsCall.List, FsError.NotFound, times = 2)
            seen.clear()

            volumes.mount(card, provider)
            advanceUntilIdle()

            assertEquals(listOf("a.gba"), names())
            assertEquals(emptyList<FsError>(), seen.mapNotNull { it.error })
        }

    @Test
    fun `a card served in another way, as after a grant, keeps its rows until it is read`() =
        test {
            val other = InMemoryProvider(batchSize = 1).apply { addFolder(roms, file("a.gba"), file("b.gba")) }
            seen.clear()

            volumes.mount(card, other)
            advanceUntilIdle()

            assertEquals(listOf(listOf("a.gba", "b.gba")), seen.map { listing -> listing.entries.map { it.name } })
        }

    @Test
    fun `a folder that is gone from the card says so, also when the card comes back`() =
        test {
            provider.delete(roms.child("a.gba"))
            provider.delete(roms)
            advanceUntilIdle()
            assertEquals(FsError.NotFound, seen.last().error)

            volumes.unmount(card.id)
            advanceUntilIdle()
            volumes.mount(card, provider)
            advanceUntilIdle()

            assertEquals(FsError.NotFound, seen.last().error)
        }
}
