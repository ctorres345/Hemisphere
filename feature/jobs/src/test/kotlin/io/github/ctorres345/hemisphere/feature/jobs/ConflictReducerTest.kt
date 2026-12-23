package io.github.ctorres345.hemisphere.feature.jobs

import io.github.ctorres345.hemisphere.core.domain.jobs.ObservedJob
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.ConflictChoice.KeepBoth
import io.github.ctorres345.hemisphere.core.model.ConflictChoice.Replace
import io.github.ctorres345.hemisphere.core.model.ConflictChoice.Skip
import io.github.ctorres345.hemisphere.core.model.ConflictId
import io.github.ctorres345.hemisphere.core.model.ConflictSide
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the conflict sheet shows and sends, with the reducer and the question alone. */
class ConflictReducerTest {
    private val file = JobSamples.file(10, JobSamples.OLD)
    private val waiting = JobSamples.waiting
    private val id = waiting.state.id

    @Test
    fun `Replace is a choice only where the job offers it, the others always`() {
        fun choices(canReplace: Boolean) =
            JobSamples
                .onto(file, file)
                .copy(canReplace = canReplace)
                .choices
                .toList()

        assertEquals(listOf(Skip, Replace, KeepBoth), choices(canReplace = true))
        assertEquals(listOf(Skip, KeepBoth), choices(canReplace = false))
    }

    @Test
    fun `each button answers the conflict on screen, for all only when that is ticked`() {
        val shown = shown(waiting)
        val ticked = reduce(shown, QueueResult.ApplyToAllSet(on = true))

        ConflictChoice.entries.forEach { choice ->
            assertEquals(QueueIntent.Answer(id, ConflictId(40), choice, false), shown.question?.answer(choice))
            assertEquals(QueueIntent.Answer(id, ConflictId(40), choice, true), ticked.question?.answer(choice))
        }
        val unticked = reduce(ticked, QueueResult.ApplyToAllSet(on = false))
        assertEquals(QueueIntent.Answer(id, ConflictId(40), Skip, false), unticked.question?.answer(Skip))
    }

    @Test
    fun `a job of one file has no other conflicts to answer for`() {
        val details = checkNotNull(waiting.state.conflict).details
        val one = waiting.copy(state = waiting.state.copy(roots = listOf(details.source)))
        val inFolder = waiting.copy(state = waiting.state.copy(roots = listOfNotNull(details.source.parent())))

        val question = questionOf(one).copy(applyToAll = true)
        assertFalse(question.mayAskAgain)
        assertFalse(questionOf(inFolder.copy(state = inFolder.state.copy(kind = JobKind.Restore))).mayAskAgain)
        assertFalse(question.answer(Skip).applyToAll)
        assertTrue(questionOf(inFolder).mayAskAgain)
    }

    @Test
    fun `the chip opens the question of a waiting job over the queue sheet, else the queue sheet alone`() {
        val asked = reduce(closed(JobSamples.running, waiting), QueueResult.SheetOpened)
        assertEquals(questionOf(waiting) to true, asked.question to asked.sheetOpen)

        val plain = reduce(closed(JobSamples.running), QueueResult.SheetOpened)
        assertEquals(null to true, plain.question to plain.sheetOpen)
    }

    @Test
    fun `leaving the question keeps the job waiting, with the chip saying so and the queue sheet on that job`() {
        val left = reduce(shown(JobSamples.running, waiting), QueueResult.QuestionLeft)

        assertNull(left.question)
        assertEquals(listOf(JobSamples.running, waiting), left.active)
        assertEquals(true, left.chip?.waiting)
        assertEquals(id to true, left.startOn to left.sheetOpen)
        assertEquals(questionOf(waiting), reduce(left, QueueResult.QuestionShown(id)).question)
    }

    @Test
    fun `an answered job shows as running at once, also when an older list still has the question`() {
        val answered = answered(JobSamples.done, waiting)
        val again = reduce(answered, QueueResult.JobsLoaded(listOf(JobSamples.done, waiting)))

        listOf(answered, again).forEach { state ->
            assertNull(state.question)
            assertEquals(listOf(JobStatus.Running to null), state.active.map { it.state.status to it.state.conflict })
            assertEquals(listOf(JobSamples.done), state.finished)
            assertEquals(false, state.chip?.waiting)
        }
    }

    @Test
    fun `the next question of an answered job opens by itself, unticked`() {
        val state = reduce(answered(waiting), QueueResult.JobsLoaded(listOf(next)))

        assertEquals(questionOf(next), state.question)
        assertEquals(next, state.announced)
        val left = reduce(state, QueueResult.QuestionLeft)
        assertNull(reduce(left, QueueResult.JobsLoaded(listOf(next))).question)
    }

    @Test
    fun `the next question does not open once the user left or changed the queue, nor does one of another job`() {
        val closed = reduce(answered(waiting), QueueResult.SheetClosed)
        assertNull(reduce(closed, QueueResult.JobsLoaded(listOf(next))).question)

        val changed = reduce(answered(waiting), QueueResult.ChangeEnded(saved = true))
        assertNull(reduce(changed, QueueResult.JobsLoaded(listOf(next))).question)

        val other = next.copy(state = next.state.copy(id = JobId(90)))
        assertNull(reduce(answered(waiting), QueueResult.JobsLoaded(listOf(other))).question)
    }

    @Test
    fun `an answer that came too late closes its own question only`() {
        val late = QueueResult.Answered(ConflictId(39), taken = false)
        assertEquals(questionOf(waiting), reduce(shown(waiting), late).question)
        assertNull(reduce(shown(waiting), late.copy(conflict = ConflictId(40))).question)
    }

    @Test
    fun `an answer that was not saved stays on screen and says so`() {
        val failed = reduce(shown(waiting), QueueResult.ChangeEnded(saved = false))

        assertEquals(questionOf(waiting) to true, failed.question to failed.changeFailed)
        assertFalse(reduce(failed, QueueResult.QuestionLeft).changeFailed)
    }

    @Test
    fun `the question goes away when its job stops asking it, and stays as it is while other jobs change`() {
        val ticked = reduce(shown(JobSamples.running, waiting), QueueResult.ApplyToAllSet(on = true))
        val kept = reduce(ticked, QueueResult.JobsLoaded(listOf(JobSamples.queued, waiting)))
        assertEquals(ticked.question, kept.question)

        val paused = waiting.copy(state = waiting.state.copy(status = JobStatus.Paused))
        listOf(listOf(paused), listOf(next), emptyList()).forEach { jobs ->
            assertNull(reduce(ticked, QueueResult.JobsLoaded(jobs)).question)
        }
    }

    @Test
    fun `a question asked for before the jobs are loaded opens with them, once`() {
        val early = reduce(QueueUiState(), QueueResult.QuestionShown(id))
        assertEquals(null to true, early.question to early.sheetOpen)

        val loaded = reduce(early, QueueResult.JobsLoaded(listOf(JobSamples.running, waiting)))
        assertEquals(questionOf(waiting), loaded.question)
        val left = reduce(loaded, QueueResult.QuestionLeft)
        assertNull(reduce(left, QueueResult.JobsLoaded(listOf(waiting))).question)
    }

    @Test
    fun `asking for a job that waits for nothing shows the queue sheet`() {
        val state = reduce(closed(JobSamples.running, waiting), QueueResult.QuestionShown(JobSamples.running.state.id))

        assertEquals(null to true, state.question to state.sheetOpen)
        assertEquals(JobSamples.running.state.id, state.startOn)
    }

    @Test
    fun `the incoming one is said to be newer, older or larger only when it is`() {
        fun differences(
            incoming: ConflictSide,
            existing: ConflictSide?,
        ) = questionOf(JobSamples.asking(JobSamples.onto(incoming, existing))).differences()

        val new = JobSamples.file(20, JobSamples.NEW)
        assertEquals(listOf(Difference.Newer, Difference.Larger), differences(new, file))
        assertEquals(listOf(Difference.Older), differences(file, new))
        assertEquals(emptyList<Difference>(), differences(file, file))
        assertEquals(emptyList<Difference>(), differences(file.copy(modified = JobSamples.OLD.plusSeconds(1)), file))
        assertEquals(listOf(Difference.Newer), differences(file.copy(modified = JobSamples.OLD.plusSeconds(2)), file))
        assertEquals(emptyList<Difference>(), differences(new, null))
        assertEquals(emptyList<Difference>(), differences(new, ConflictSide(new.kind)))
    }

    private val next = JobSamples.asking(JobSamples.onto(file, file), conflict = 41)

    /** The state just after the first conflict of [waiting] was answered. */
    private fun answered(vararg jobs: ObservedJob) =
        reduce(shown(*jobs), QueueResult.Answered(ConflictId(40), taken = true))

    private fun questionOf(job: ObservedJob) = checkNotNull(job.question())

    private fun closed(vararg jobs: ObservedJob) = JobSamples.state(*jobs).copy(sheetOpen = false)

    private fun shown(vararg jobs: ObservedJob) = reduce(closed(*jobs), QueueResult.QuestionShown(id))
}
