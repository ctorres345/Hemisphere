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
}
