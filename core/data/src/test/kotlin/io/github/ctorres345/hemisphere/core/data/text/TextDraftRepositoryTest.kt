package io.github.ctorres345.hemisphere.core.data.text

import io.github.ctorres345.hemisphere.core.model.FileVersion
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.LineEnding
import io.github.ctorres345.hemisphere.core.model.ProviderRef
import io.github.ctorres345.hemisphere.core.model.TextDraft
import io.github.ctorres345.hemisphere.core.model.TextEncoding
import io.github.ctorres345.hemisphere.core.model.TextFormat
import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TextDraftRepositoryTest {
    private val files = PrivateFiles(RuntimeEnvironment.getApplication(), "text-drafts")
    private val folder = RuntimeEnvironment.getApplication().noBackupFilesDir.resolve("text-drafts")
    private val path = FsPath.root(VolumeId("sd"), caseInsensitive = true).child("Notes.txt")

    /** A half of a surrogate pair is in no encoding, yet the user can have it in the text for a moment. */
    private val draft =
        TextDraft(
            text = "a\nñ 😀 \uD83D",
            format = TextFormat(TextEncoding.Utf16Be, hasMark = true, lineEnding = LineEnding.CrLf),
            version = FileVersion("abc"),
        )

    private fun TestScope.repository(now: Long = System.currentTimeMillis()) =
        FileTextDrafts(files, StandardTestDispatcher(testScheduler)) { now }

    @Test
    fun `a draft comes back after a restart until it is deleted`() =
        runTest {
            assertNull(repository().get(path))
            assertTrue(repository().save(path, draft))
            assertEquals(draft, repository().get(path))

            repository().delete(path)
            assertNull(repository().get(path))
            assertEquals(emptyList<String>(), folder.list().orEmpty().toList())
        }

    @Test
    fun `each file has its own draft, however its path was found`() =
        runTest {
            repository().save(path, draft)
            assertEquals(draft, repository().get(path.parent().child("notes.TXT", ProviderRef("7"))))
            assertNull(repository().get(path.parent().child("Other.txt")))
        }

    @Test
    fun `the file's name does not show in private storage`() =
        runTest {
            repository().save(path, draft)
            assertTrue(folder.list().orEmpty().none { "notes" in it.lowercase() })
        }

    @Test
    fun `a broken draft is as none`() =
        runTest {
            repository().save(path, draft)
            val file = folder.listFiles().orEmpty().single()
            for (bytes in listOf(ByteArray(0), ByteArray(3), ByteArray(40))) {
                file.writeBytes(bytes)
                assertNull(repository().get(path))
            }
        }

    @Test
    fun `a draft that nobody came back for goes after 30 days`() =
        runTest {
            val other = path.parent().child("Other.txt")
            repository().save(path, draft)
            val now = System.currentTimeMillis()

            repository(now + 29 * DAY).save(other, draft)
            assertEquals(draft, repository().get(path))
            repository(now + 31 * DAY).save(other, draft)
            assertNull(repository().get(path))
        }

    @Test
    fun `a draft that cannot be written says so`() =
        runTest {
            folder.parentFile?.mkdirs()
            folder.writeText("in the way")
            assertFalse(repository().save(path, draft))
            assertNull(repository().get(path))
        }

    private companion object {
        const val DAY = 24L * 60 * 60 * 1000
    }
}
