package io.github.ctorres345.hemisphere.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JobProgressPercentTest {
    @Test
    fun `percent handles unknown, huge and stale totals`() {
        assertNull(JobProgress().percent)
        assertNull(JobProgress(itemsTotal = 0, bytesTotal = 0).percent)
        assertEquals(50, JobProgress(bytesDone = Long.MAX_VALUE / 2, bytesTotal = Long.MAX_VALUE).percent)
        assertEquals("the file grew", 100, JobProgress(bytesDone = 9, bytesTotal = 3).percent)
    }

    @Test
    fun `a job without bytes counts items`() {
        assertEquals(25, JobProgress(itemsDone = 1, itemsTotal = 4, bytesTotal = 0).percent)
    }
}
