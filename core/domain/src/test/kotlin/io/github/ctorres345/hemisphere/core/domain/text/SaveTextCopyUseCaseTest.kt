package io.github.ctorres345.hemisphere.core.domain.text

import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.model.FileVersion
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.TextEncoding
import io.github.ctorres345.hemisphere.core.model.TextFormat
import io.github.ctorres345.hemisphere.core.testing.FakeTextFileRepository
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class SaveTextCopyUseCaseTest {
    private val memory = InMemoryProvider()
    private val root = FsPath.root(FakeVolumeRepository.TEST_VOLUME)
    private val volumes = FakeVolumeRepository(memory, root)
    private val files = FakeTextFileRepository()
    private val path = root.child("a.txt")

    private suspend fun TestScope.copy(
        text: String,
        format: TextFormat = TextFormat(),
    ) = SaveTextCopyUseCase(files, volumes, StandardTestDispatcher(testScheduler))(path, text, format)

    @Test
    fun `the copy gets the first free name`() =
        runTest {
            memory.putFile(path, ByteArray(1))
            memory.putFile(root.child("a (2).txt"), ByteArray(1))
            assertEquals(SaveTextResult.Saved(root.child("a (3).txt"), FileVersion("mine")), copy("mine"))
            assertEquals("mine", files.files[root.child("a (3).txt")]?.decodeToString())
        }

    @Test
    fun `a file that is gone still gets a copy beside where it was`() =
        runTest { assertEquals(SaveTextResult.Saved(root.child("a (2).txt"), FileVersion("mine")), copy("mine")) }

    @Test
    fun `a name that another app takes meanwhile is passed over`() =
        runTest {
            files.files[root.child("a (2).txt")] = "theirs".encodeToByteArray()
            assertEquals(SaveTextResult.Saved(root.child("a (3).txt"), FileVersion("mine")), copy("mine"))
            assertEquals("theirs", files.files[root.child("a (2).txt")]?.decodeToString())
        }

    @Test
    fun `a character the encoding does not have and a card that is out save nothing`() =
        runTest {
            assertEquals(SaveTextResult.CannotEncode, copy("€", TextFormat(TextEncoding.Latin1)))
            volumes.unmount(root.volume)
            assertEquals(SaveTextResult.Failed(FsError.VolumeUnavailable), copy("mine"))
            assertEquals(emptyMap<FsPath, ByteArray>(), files.files)
        }
}
