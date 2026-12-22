package io.github.ctorres345.hemisphere.core.jobs.conflict

import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobRunner
import io.github.ctorres345.hemisphere.core.jobs.JobsTestKit
import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.jobs.answer
import io.github.ctorres345.hemisphere.core.jobs.awaitConflict
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.bytes
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.copyRequest
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.dst
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.src
import io.github.ctorres345.hemisphere.core.jobs.id
import io.github.ctorres345.hemisphere.core.jobs.waitFor
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.ConflictChoice.Replace
import io.github.ctorres345.hemisphere.core.model.ConflictChoice.Skip
import io.github.ctorres345.hemisphere.core.model.ConflictDetails
import io.github.ctorres345.hemisphere.core.model.ConflictSide
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

/** "Apply to all" answers later conflicts, but never agrees to lose files for good (HEM-48). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ApplyToAllConflictTest {
    private val new = src.child("a.txt")

    @Test
    fun `apply to all Replace asks again once the volume has lost its Trash`() =
        runBlocking<Unit> {
            val kit = CopyTestKit()
            val names = listOf("a", "b", "c", "d")
            names.forEach { kit.memory.putFile(src.child(it), bytes(9)) }
            (names - "b").forEach { kit.memory.putFile(dst.child(it), bytes(5)) }
            kit.memory.addFolder(dst.child("b"))
            val id = kit.enqueue(copyRequest(*names.map { src.child(it) }.toTypedArray()))
            assertFalse(kit.queue.answer(id, Replace, applyToAll = true).permanent)
            kit.queue.awaitConflict(id)
            kit.queue.pause(id)
            kit.awaitStatus(id, JobStatus.Paused)
            kit.loseTrash()

            kit.queue.resume(id)
            kit.queue.answer(id, Skip)
            val again = kit.queue.answer(id, Replace, applyToAll = true)

            assertEquals(dst.child("c") to true, again.target to again.permanent)
            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            val decided = kit.records(id).filter { it.type != RecordType.UndoStep.name }
            assertEquals(listOf("Replace", "Skip", "Replace", "Replace"), decided.map { it.type })
            assertEquals(listOf(true, false, false, false), decided.map { it.detail != null })
            kit.close()
        }

    @Test
    fun `apply to all Replace asks again on a card without Trash, and once agreed there goes on`() =
        runBlocking<Unit> {
            val jobs = JobsTestKit()
            val runner = AskingRunner(listOf(false, true, true, false))
            val queue = jobs.queue(runners = mapOf(JobKind.Copy to runner))
            val id = queue.enqueue(JobRequest(JobKind.Copy, listOf(new), dst)).id()

            queue.answer(id, Replace, applyToAll = true)
            val second = queue.answer(id, Replace, applyToAll = true)

            assertTrue("the second question is about losing the file", second.permanent)
            jobs.waitFor { runner.answers.size == 4 }
            assertEquals(List(4) { Replace }, runner.answers.toList())
            jobs.close()
        }

    private class AskingRunner(
        private val permanent: List<Boolean>,
    ) : JobRunner {
        val answers = CopyOnWriteArrayList<ConflictChoice>()

        override suspend fun run(job: JobContext) {
            permanent.forEachIndexed { i, forGood ->
                val file = ConflictSide(Entry.Kind.File, 1)
                answers +=
                    job.ask(ConflictDetails(src.child("$i"), dst.child("$i"), file, file, canReplace = true, forGood))
            }
        }
    }
}
