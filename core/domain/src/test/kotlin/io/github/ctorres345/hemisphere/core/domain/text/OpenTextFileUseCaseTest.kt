package io.github.ctorres345.hemisphere.core.domain.text

import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.testing.FakeTextFileRepository
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class OpenTextFileUseCaseTest {
    private val files = FakeTextFileRepository()
    private val path = FsPath.root(VolumeId("sd")).child("a.txt")

    private suspend fun TestScope.open(bytes: ByteArray): OpenTextResult {
        files.files[path] = bytes
        return OpenTextFileUseCase(files, StandardTestDispatcher(testScheduler))(path)
    }

    private fun lines(bytes: Int) = ByteArray(bytes) { if (it % 80 == 79) '\n'.code.toByte() else 'a'.code.toByte() }

    private fun OpenTextResult.reason() = (this as OpenTextResult.Opened).file.readOnly

    @Test
    fun `a file up to 1 MB can be changed, one up to 10 MB only read, and a larger one does not open`() =
        runTest {
            assertEquals(null, open(lines(MAX_EDIT_BYTES)).reason())
            assertEquals(ReadOnlyReason.TooLarge, open(lines(MAX_EDIT_BYTES + 1)).reason())
            assertEquals(ReadOnlyReason.TooLarge, open(lines(MAX_READ_BYTES)).reason())
            assertEquals(OpenTextResult.Failed(FsError.FileTooLarge), open(lines(MAX_READ_BYTES + 1)))
        }

    @Test
    fun `one very long line can only be read`() =
        runTest {
            assertEquals(null, open(ByteArray(MAX_EDIT_LINE) { 97 }).reason())
            assertEquals(ReadOnlyReason.LongLines, open(ByteArray(MAX_EDIT_LINE + 1) { 97 }).reason())
            val mostlyCr = "a\n" + "bb\r".repeat(MAX_EDIT_LINE)
            assertEquals(ReadOnlyReason.LongLines, open(mostlyCr.encodeToByteArray()).reason())
        }

    @Test
    fun `a file on storage that cannot be written says so`() =
        runTest {
            files.readOnly += path
            assertEquals(ReadOnlyReason.Storage, open(lines(100)).reason())
        }

    @Test
    fun `binary content and a missing file are told apart`() =
        runTest {
            assertEquals(OpenTextResult.NotText, open(ByteArray(100)))
            files.files.clear()
            assertEquals(
                OpenTextResult.Failed(FsError.NotFound),
                OpenTextFileUseCase(files, StandardTestDispatcher(testScheduler))(path),
            )
        }
}
