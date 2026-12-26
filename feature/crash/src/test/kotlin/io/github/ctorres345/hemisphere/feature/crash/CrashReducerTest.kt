package io.github.ctorres345.hemisphere.feature.crash

import org.junit.Assert.assertEquals
import org.junit.Test

class CrashReducerTest {
    private val offered = CrashUiState(report = "report")

    @Test
    fun `a report is offered once it is read`() {
        assertEquals(offered, reduce(CrashUiState(), CrashResult.Loaded("report")))
        assertEquals(CrashUiState(), reduce(CrashUiState(), CrashResult.Loaded(null)))
    }

    @Test
    fun `closing offers nothing any more`() {
        assertEquals(CrashUiState(), reduce(offered, CrashResult.Closed))
    }
}
