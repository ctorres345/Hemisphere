package io.github.ctorres345.hemisphere.feature.settings

import io.github.ctorres345.hemisphere.core.model.Accent
import io.github.ctorres345.hemisphere.core.model.Settings
import io.github.ctorres345.hemisphere.core.model.ThemeSetting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The reducer alone: pure state in, state out. */
class SettingsReducerTest {
    @Test
    fun `the first state waits for the saved settings`() {
        assertNull(SettingsUiState().settings)
    }

    @Test
    fun `loaded settings replace the state`() {
        val saved = Settings(theme = ThemeSetting.AMOLED, accent = Accent.Violet, trashRetentionDays = 7)

        val state = reduce(SettingsUiState(), SettingsResult.SettingsLoaded(saved))

        assertEquals(SettingsUiState(settings = saved), state)
    }

    @Test
    fun `clearing an old save error keeps the newer one`() {
        val first = reduce(SettingsUiState(), SettingsResult.SaveFailed)
        val second = reduce(first, SettingsResult.SaveFailed)

        val state = reduce(second, SettingsResult.SaveErrorCleared(checkNotNull(first.saveFailed)))

        assertEquals(second, state)
    }

    @Test
    fun `a failure after a cleared one gets a new number`() {
        val first = reduce(SettingsUiState(), SettingsResult.SaveFailed)
        val cleared = reduce(first, SettingsResult.SaveErrorCleared(checkNotNull(first.saveFailed)))
        assertNull(cleared.saveFailed)

        val second = reduce(cleared, SettingsResult.SaveFailed)

        assertNotEquals(first.saveFailed, second.saveFailed)
    }
}
