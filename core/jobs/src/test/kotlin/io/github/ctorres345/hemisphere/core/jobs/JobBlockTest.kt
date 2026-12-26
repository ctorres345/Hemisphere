package io.github.ctorres345.hemisphere.core.jobs

import io.github.ctorres345.hemisphere.core.jobs.copy.pauseForSpace
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.JobStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class JobBlockTest {
    @Test
    fun `a job paused by a pulled card needs its card`() {
        val error = assertThrows(JobPausedException::class.java) { pauseForVolume() }.message

        assertEquals(true to false, blocks(paused(error)))
        assertEquals(true to false, blocks(paused(null).copy(needsVolumeConfirmation = true)))
    }

    @Test
    fun `a job paused by a full destination needs space`() {
        val error = assertThrows(JobPausedException::class.java) { pauseForSpace() }.message

        assertEquals(false to true, blocks(paused(error)))
    }

    @Test
    fun `a job the user paused, and one that goes on, need nothing`() {
        assertEquals(false to false, blocks(paused(null)))
        assertEquals(false to false, blocks(paused(VOLUME_GONE).copy(status = JobStatus.Queued)))
    }

    @Test
    fun `a failed job names its known error, also after other words`() {
        val failed = paused(null).copy(status = JobStatus.Failed)
        val error = assertThrows(JobFailedException::class.java) { FsError.ReadOnly.fail() }.message

        assertEquals(FsError.ReadOnly, failed.copy(error = error).failure)
        assertEquals(FsError.AccessDenied, failed.copy(error = "Nothing could be copied: AccessDenied").failure)
        assertNull(failed.copy(error = describe(FsError.Io("secret"))).failure)
        assertNull(paused(error).failure)
    }

    @Test
    fun `an unsupported step is told only for an archive, the one job where it is about the kind of file`() {
        val failed = paused(describe(FsError.Unsupported)).copy(status = JobStatus.Failed)

        assertEquals(FsError.Unsupported, failed.copy(kind = JobKind.Extract).failure)
        assertNull(failed.copy(kind = JobKind.Trash).failure)
        assertEquals(
            FsError.PasswordNotSupported,
            failed.copy(error = describe(FsError.PasswordNotSupported)).failure,
        )
    }

    private fun blocks(job: JobState) = job.needsCard to job.needsSpace

    private fun paused(error: String?) = JobState(JobId(1), JobKind.Copy, JobStatus.Paused, error = error)
}
