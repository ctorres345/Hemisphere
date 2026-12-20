package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ObserveFolderReadyUseCaseTest {
    @Test
    fun `a folder is ready only once a granted folder can be read`() =
        runTest {
            val repository = FakeVolumeRepository()
            val ready = ObserveFolderReadyUseCase(repository)
            val folder = Volume(VolumeId("content://tree"), "Notes", Volume.Kind.GrantedFolder)
            assertFalse(ready().first())

            repository.mount(folder.copy(access = Volume.Access.NeedsGrant), InMemoryProvider())
            assertFalse(ready().first())

            repository.mount(folder, InMemoryProvider())
            assertTrue(ready().first())
        }

    @Test
    fun `a card served through its root grant is ready too, internal storage is not`() =
        runTest {
            val repository = FakeVolumeRepository()
            val ready = ObserveFolderReadyUseCase(repository)
            repository.mount(Volume(VolumeId("primary"), "Internal", Volume.Kind.Internal), InMemoryProvider())
            assertFalse(ready().first())

            repository.mount(Volume(VolumeId("1234-ABCD"), "SD card", Volume.Kind.SdCard), InMemoryProvider())
            assertTrue(ready().first())
        }

    @Test
    fun `a read-only card is ready, its folders can be read`() =
        runTest {
            val repository = FakeVolumeRepository()
            val ready = ObserveFolderReadyUseCase(repository)
            repository.mount(
                Volume(VolumeId("1234-ABCD"), "SD card", Volume.Kind.SdCard, access = Volume.Access.ReadOnly),
                InMemoryProvider(),
            )

            assertTrue(ready().first())
        }
}
