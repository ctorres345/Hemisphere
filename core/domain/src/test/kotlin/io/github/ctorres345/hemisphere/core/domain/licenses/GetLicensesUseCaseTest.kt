package io.github.ctorres345.hemisphere.core.domain.licenses

import io.github.ctorres345.hemisphere.core.testing.FakeLicensesRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class GetLicensesUseCaseTest {
    @Test
    fun `passes the repository's licenses through`() =
        runTest {
            assertEquals(FakeLicensesRepository.SAMPLE, GetLicensesUseCase(FakeLicensesRepository())())
        }
}
