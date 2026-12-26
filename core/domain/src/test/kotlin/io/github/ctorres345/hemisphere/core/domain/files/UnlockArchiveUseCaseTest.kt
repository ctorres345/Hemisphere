package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.model.ArchivePassword
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnlockArchiveUseCaseTest {
    private val storage = InMemoryProvider()
    private val volumes = FakeVolumeRepository(storage)
    private val archive = volumes.homeFolder().child("game.7z")
    private val unlock = UnlockArchiveUseCase(volumes)

    @Test
    fun `only the right password opens an archive, and then it stays open`() =
        runTest {
            storage.putFile(archive, ByteArray(1))
            volumes.locked[archive] = "secret"

            assertEquals(FsResult.Err(FsError.PasswordNeeded), unlock(archive, ArchivePassword("wrong")))
            assertTrue(volumes.isLocked(archive))
            assertEquals(FsResult.Ok(Unit), unlock(archive, ArchivePassword("secret")))
            assertFalse(volumes.isLocked(archive))
        }

    @Test
    fun `an archive that is gone is told as such`() =
        runTest {
            assertEquals(FsResult.Err(FsError.NotFound), unlock(archive, ArchivePassword("secret")))
            assertFalse(volumes.isLocked(archive))
        }
}
