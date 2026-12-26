package io.github.ctorres345.hemisphere.core.domain.settings

import io.github.ctorres345.hemisphere.core.testing.FakeSettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class SetShowHiddenFilesUseCaseTest {
    private val repo = FakeSettingsRepository()

    @Test
    fun `passes the choice to the repository`() =
        runTest {
            SetShowHiddenFilesUseCase(repo)(true)
            assertEquals(true, repo.settings.first().showHiddenFiles)
        }
}
