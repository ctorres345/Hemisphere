package io.github.ctorres345.hemisphere.feature.settings.licenses

import io.github.ctorres345.hemisphere.core.domain.licenses.GetLicensesUseCase
import io.github.ctorres345.hemisphere.core.domain.settings.ObserveSettingsUseCase
import io.github.ctorres345.hemisphere.core.model.LayoutPin
import io.github.ctorres345.hemisphere.core.model.Orientation
import io.github.ctorres345.hemisphere.core.model.Settings
import io.github.ctorres345.hemisphere.core.testing.FakeLicensesRepository
import io.github.ctorres345.hemisphere.core.testing.FakeSettingsRepository
import io.github.ctorres345.hemisphere.core.testing.MainDispatcherRule
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class LicensesViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val settings = FakeSettingsRepository()

    private fun viewModel() =
        LicensesViewModel(GetLicensesUseCase(FakeLicensesRepository()), ObserveSettingsUseCase(settings))

    @Test
    fun `the licenses load at start, and one can be opened and closed`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            assertEquals(FakeLicensesRepository.SAMPLE, viewModel.state.value.licenses)
            assertNull(viewModel.state.value.open)

            viewModel.onIntent(LicensesIntent.Open(LicenseOwner.Library("g:protobuf")))
            assertEquals(LicenseOwner.Library("g:protobuf"), viewModel.state.value.open)

            viewModel.onIntent(LicensesIntent.Close)
            assertNull(viewModel.state.value.open)
        }

    @Test
    fun `the screen follows the saved settings`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            assertEquals(Settings.DEFAULT, viewModel.state.value.settings)

            settings.setLayoutPin(Orientation.Landscape, LayoutPin.Single)
            assertEquals(Settings(layoutPinLandscape = LayoutPin.Single), viewModel.state.value.settings)
        }
}
