package io.github.ctorres345.hemisphere.core.domain.settings

import io.github.ctorres345.hemisphere.core.model.ViewMode
import io.github.ctorres345.hemisphere.core.testing.FakeSettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class SetViewModeUseCaseTest {
    private val repo = FakeSettingsRepository()

    @Test
    fun `passes the choice to the repository`() =
        runTest {
            SetViewModeUseCase(repo)(ViewMode.Grid)
            assertEquals(ViewMode.Grid, repo.settings.first().viewMode)
        }
}
