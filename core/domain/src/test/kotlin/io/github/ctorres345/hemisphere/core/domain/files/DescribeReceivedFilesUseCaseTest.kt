package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.testing.FakeReceivedFiles
import io.github.ctorres345.hemisphere.core.model.ReceivedFile
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class DescribeReceivedFilesUseCaseTest {
    private val sent = FakeReceivedFiles()
    private val describe = DescribeReceivedFilesUseCase(sent)

    @Test
    fun `names are shown as they will be saved, each file once, without what is never read`() =
        runTest {
            sent.send("content://a/1", "../../a.jpg", ByteArray(5))
            sent.send("content://a/2", "b")

            assertEquals(
                listOf(ReceivedFile("content://a/1", "a.jpg", 5), ReceivedFile("content://a/2", "b", 1)),
                describe(listOf("content://a/1", "file:///x", "content://a/2", "content://a/1")),
            )
        }

    @Test
    fun `a file that may not be read stays, for its job to say so`() =
        runTest {
            sent.send("content://a/1", "a.jpg")
            sent.revoked = true

            assertEquals(listOf(ReceivedFile("content://a/1", "file")), describe(listOf("content://a/1")))
        }
}
