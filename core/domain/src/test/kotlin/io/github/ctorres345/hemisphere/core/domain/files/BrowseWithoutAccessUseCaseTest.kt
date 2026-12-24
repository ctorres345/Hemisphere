package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.testing.FakeAccessChoiceRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowseWithoutAccessUseCaseTest {
    @Test
    fun `the choice is saved`() =
        runTest {
            val choice = FakeAccessChoiceRepository()

            BrowseWithoutAccessUseCase(choice)()

            assertTrue(choice.browsesWithoutAccess.first())
        }
}
