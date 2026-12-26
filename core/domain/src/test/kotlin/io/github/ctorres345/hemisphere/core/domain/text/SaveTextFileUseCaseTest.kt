package io.github.ctorres345.hemisphere.core.domain.text

import io.github.ctorres345.hemisphere.core.data.text.FileWriteResult
import io.github.ctorres345.hemisphere.core.model.FileVersion
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.TextEncoding
import io.github.ctorres345.hemisphere.core.model.TextFormat
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.testing.FakeTextFileRepository
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class SaveTextFileUseCaseTest {
    private val files = FakeTextFileRepository()
    private val path = FsPath.root(VolumeId("sd")).child("a.txt")
    private val latin = TextFormat(TextEncoding.Latin1)

    private suspend fun TestScope.save(
        text: String,
        version: FileVersion?,
    ) = SaveTextFileUseCase(files, StandardTestDispatcher(testScheduler))(path, text, latin, version)

    @Test
    fun `the text is saved in the file's encoding`() =
        runTest {
            files.files[path] = "old".encodeToByteArray()
            assertEquals(SaveTextResult.Saved(path, FileVersion("é")), save("é", FileVersion("old")))
            assertArrayEquals(byteArrayOf(0xE9.toByte()), files.files[path])
        }

    @Test
    fun `a character the encoding does not have saves nothing`() =
        runTest {
            files.files[path] = "old".encodeToByteArray()
            assertEquals(SaveTextResult.CannotEncode, save("€", version = null))
            assertEquals("old", files.files[path]?.decodeToString())
        }

    @Test
    fun `a changed file, a file in use and a failure are passed on`() =
        runTest {
            files.files[path] = "theirs".encodeToByteArray()
            assertEquals(SaveTextResult.Changed, save("mine", FileVersion("old")))
            files.nextWrite = FileWriteResult.InUse
            assertEquals(SaveTextResult.InUse, save("mine", version = null))
            files.nextWrite = FileWriteResult.Failed(FsError.NoSpace)
            assertEquals(SaveTextResult.Failed(FsError.NoSpace), save("mine", version = null))
        }
}
