package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.root
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ObserveCommonFoldersUseCaseTest {
    private val provider = InMemoryProvider()
    private val volumes = FakeVolumeRepository(provider)
    private val home = volumes.homeFolder()
    private val observe = ObserveCommonFoldersUseCase(ObserveVolumesUseCase(volumes), volumes)

    @Test
    fun `only the common folders that exist are listed, always in the same order`() =
        runTest {
            provider.addFolder(home.child("Pictures"))
            provider.addFolder(home.child("Download"))
            provider.addFolder(home.child("Other"))
            provider.putFile(home.child("Music"), "not a folder".encodeToByteArray())

            val found = observe().first()

            assertEquals(listOf(CommonFolder.Downloads, CommonFolder.Pictures), found.keys.toList())
            assertEquals(listOf(home.child("Download"), home.child("Pictures")), found.values.toList())
        }

    @Test
    fun `a refresh finds a folder made since`() =
        runTest {
            val seen = mutableListOf<Set<CommonFolder>>()
            val refresh = MutableSharedFlow<Unit>()
            observe(refresh).onEach { seen += it.keys }.launchIn(backgroundScope)
            runCurrent()

            provider.addFolder(home.child("DCIM"))
            refresh.emit(Unit)
            runCurrent()

            assertEquals(listOf(emptySet(), setOf(CommonFolder.Camera)), seen)
        }

    @Test
    fun `folders of a card are not common folders, nor is anything while internal storage needs access`() =
        runTest {
            val card = Volume(VolumeId("card"), "SD card", Volume.Kind.SdCard)
            val cardFiles = InMemoryProvider()
            cardFiles.addFolder(card.root().child("Music"))
            volumes.mount(card, cardFiles)
            assertEquals(emptySet<CommonFolder>(), observe().first().keys)

            provider.addFolder(home.child("Music"))
            assertEquals(setOf(CommonFolder.Music), observe().first().keys)
            val locked =
                Volume(home.volume, "Internal storage", Volume.Kind.Internal, access = Volume.Access.NeedsGrant)
            volumes.mount(locked, provider)
            assertEquals(emptySet<CommonFolder>(), observe().first().keys)
        }
}
