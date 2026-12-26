package io.github.ctorres345.hemisphere.feature.crash

import io.github.ctorres345.hemisphere.core.domain.crash.DeleteCrashReportUseCase
import io.github.ctorres345.hemisphere.core.domain.crash.GetCrashReportUseCase
import io.github.ctorres345.hemisphere.core.testing.FakeCrashReportRepository
import io.github.ctorres345.hemisphere.core.testing.MainDispatcherRule
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/** Real use cases over a fake report. */
class CrashViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val reports = FakeCrashReportRepository("report")

    private fun viewModel() = CrashViewModel(GetCrashReportUseCase(reports), DeleteCrashReportUseCase(reports))

    @Test
    fun `after a crash the report is offered, and again until it is closed`() =
        runTest(main.dispatcher) {
            assertEquals("report", viewModel().state.value.report)
            assertEquals("report", viewModel().state.value.report)
        }

    @Test
    fun `without a crash nothing is offered`() =
        runTest(main.dispatcher) {
            reports.saved = null
            assertNull(viewModel().state.value.report)
        }

    @Test
    fun `closing deletes the report`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.onIntent(CrashIntent.Close)
            assertNull(viewModel.state.value.report)
            assertNull(reports.saved)
            assertNull(viewModel().state.value.report)
        }
}
