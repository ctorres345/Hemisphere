package io.github.ctorres345.hemisphere.feature.settings.licenses

import io.github.ctorres345.hemisphere.core.domain.licenses.GetLicensesUseCase
import io.github.ctorres345.hemisphere.core.testing.FakeLicensesRepository
import io.github.ctorres345.hemisphere.core.testing.MainDispatcherRule
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class LicensesViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    @Test
    fun `the licenses load at start, and one can be opened and closed`() =
        runTest(main.dispatcher) {
            val viewModel = LicensesViewModel(GetLicensesUseCase(FakeLicensesRepository()))
            assertEquals(LicensesUiState(FakeLicensesRepository.SAMPLE), viewModel.state.value)

            viewModel.onIntent(LicensesIntent.Open(LicenseOwner.Library("g:protobuf")))
            assertEquals(LicenseOwner.Library("g:protobuf"), viewModel.state.value.open)

            viewModel.onIntent(LicensesIntent.Close)
            assertNull(viewModel.state.value.open)
        }
}
