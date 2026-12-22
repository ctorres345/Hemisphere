package io.github.ctorres345.hemisphere.jobs

import android.app.Application
import android.app.Notification
import android.content.ComponentName
import androidx.test.core.app.ApplicationProvider
import io.github.ctorres345.hemisphere.MainActivity
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobProgress
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import io.github.ctorres345.hemisphere.jobs.JobNotifications.Companion.percent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What the job notification says and offers. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JobNotificationsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val queue = FakeJobQueue()

    private fun shown() = JobNotifications(app).ongoing(queue.observe().value)

    private fun Notification.text(key: String) = extras.getCharSequence(key)?.toString()

    private val Notification.buttons get() = actions.orEmpty().map { it.title.toString() }

    @Test
    fun `a running copy shows its progress with Pause and Cancel`() {
        val job = queue.add()
        queue.set(job, JobStatus.Running, JobProgress(bytesDone = 1_200_000, bytesTotal = 3_000_000))
        val shown = shown()
        assertEquals("Copying files", shown.text(Notification.EXTRA_TITLE))
        assertEquals("1.2 MB of 3.0 MB", shown.text(Notification.EXTRA_TEXT))
        assertEquals(listOf("Pause", "Cancel"), shown.buttons)
        val pause = shadowOf(shown.actions.first().actionIntent)
        assertEquals(JobAction.Pause.name, pause.savedIntent.action)
        assertEquals("job:${job.value}", pause.savedIntent.dataString)
        assertTrue(pause.isImmutable)
    }

    @Test
    fun `a job without bytes counts items`() {
        val job = queue.add(JobKind.Trash)
        queue.set(job, JobStatus.Running, JobProgress(itemsDone = 2, itemsTotal = 8, bytesTotal = 0))
        assertEquals("2 of 8 items", shown().text(Notification.EXTRA_TEXT))
    }

    @Test
    fun `before the count is known it says so`() {
        queue.add(JobKind.Move)
        val shown = shown()
        assertEquals("Counting files", shown.text(Notification.EXTRA_TEXT))
        assertTrue(shown.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
    }

    @Test
    fun `a job that waits for an answer goes first and opens the app`() {
        queue.add()
        queue.add(JobKind.Move, JobStatus.WaitingForConflict)
        val shown = shown()
        assertEquals("Moving files", shown.text(Notification.EXTRA_TITLE))
        assertEquals("1 more", shown.text(Notification.EXTRA_SUB_TEXT))
        assertEquals(listOf("Answer", "Cancel"), shown.buttons)
        val answer = shadowOf(shown.actions.first().actionIntent)
        assertTrue(answer.isActivityIntent)
        assertEquals(ComponentName(app, MainActivity::class.java), answer.savedIntent.component)
    }

    @Test
    fun `percent handles unknown, huge and stale totals`() {
        assertNull(JobProgress().percent())
        assertNull(JobProgress(itemsTotal = 0, bytesTotal = 0).percent())
        assertEquals(50, JobProgress(bytesDone = Long.MAX_VALUE / 2, bytesTotal = Long.MAX_VALUE).percent())
        assertEquals("the file grew", 100, JobProgress(bytesDone = 9, bytesTotal = 3).percent())
    }
}
