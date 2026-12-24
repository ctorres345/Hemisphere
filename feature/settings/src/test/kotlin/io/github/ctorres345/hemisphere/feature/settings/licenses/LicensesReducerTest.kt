package io.github.ctorres345.hemisphere.feature.settings.licenses

import io.github.ctorres345.hemisphere.core.testing.FakeLicensesRepository
import org.junit.Assert.assertEquals
import org.junit.Test

class LicensesReducerTest {
    private val loaded = LicensesUiState(FakeLicensesRepository.SAMPLE)

    @Test
    fun `Loaded shows the licenses`() {
        assertEquals(loaded, reduce(LicensesUiState(), LicensesResult.Loaded(FakeLicensesRepository.SAMPLE)))
    }

    @Test
    fun `Opened shows one license text and Closed goes back to the list`() {
        val open = reduce(loaded, LicensesResult.Opened(LicenseOwner.App))

        assertEquals(loaded.copy(open = LicenseOwner.App), open)
        assertEquals(loaded, reduce(open, LicensesResult.Closed))
    }
}
