package io.github.ctorres345.hemisphere.core.jobs.copy

import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.jobs.JobPausedException
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.bytes
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.dst
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.root
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.src
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobProgress
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** The count and the walk meet the same items at their own pace, in either order (HEM-45). */
class CopySpaceTest {
    private val memory = InMemoryProvider()
    private val space = CopySpace(memory, root.volume, VolumeLimits.NONE, resumeAfter = null, freedRoots = emptySet())

    @Test
    fun `an item is left only between the count seeing it and the walk settling it`() {
        space.settled(at("a"), 100)
        space.counted(CountedItem(at("a"), 100))
        space.counted(CountedItem(at("b"), 50))
        space.counted(CountedItem(at("c"), 30))
        space.settled(at("b"), 50)
        space.countEnded()

        assertEquals(JobProgress(2, 3, 150, 180), totals())
    }

    @Test
    fun `files a move deleted before the count got to them do not hide that the rest is too big`() {
        memory.setCapacity(root.volume, 40)
        space.settled(at("a"), 100)
        space.counted(CountedItem(at("z"), 50))
        space.countEnded()

        assertThrows(JobPausedException::class.java) { totals() }
    }

    @Test
    fun `bytes of a file of unknown size are not taken off the files after it`() {
        space.counted(CountedItem(at("a"), 0))
        space.counted(CountedItem(at("b"), 50))
        space.fileStarted(length = 0, bytes = 0)
        space.wrote(30)
        space.countEnded()

        assertEquals(JobProgress(2, 4, 150, 200), totals())
    }

    @Test
    fun `a whole volume as a source is one item without a look inside`() {
        memory.putFile(src.child("a.bin"), bytes(9))
        val seen = mutableListOf<Long>()

        runBlocking {
            SourceCounter(VolumeLimits.NONE, resumeAfter = null) { seen += it.bytes }
                .roots(listOf(root), dst, memory, move = null) { FsResult.Ok(memory) }
        }

        assertEquals(listOf(0L), seen)
    }

    @Test
    fun `the count goes in walk order whatever order the folder is listed in`() {
        val inside = src.child("m").child("x.bin")
        listOf(src.child("z.bin"), inside, src.child("a.bin")).forEach { memory.putFile(it, bytes(1)) }
        val seen = mutableListOf<WalkPosition>()

        runBlocking {
            SourceCounter(VolumeLimits.NONE, resumeAfter = null) { seen += it.position }
                .inside(memory, src, WalkPosition(0, listOf("src")))
        }

        assertEquals(listOf(at("a.bin"), at("m").child("x.bin"), at("z.bin")), seen)
    }

    private fun at(name: String) = WalkPosition(0, listOf("src", name))

    private fun totals(): JobProgress {
        var shown = JobProgress(itemsDone = 2, bytesDone = 150)
        runBlocking { space.whenCounted(shown) { shown = it } }
        return shown
    }
}
