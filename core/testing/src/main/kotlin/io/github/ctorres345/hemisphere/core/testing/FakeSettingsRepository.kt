package io.github.ctorres345.hemisphere.core.testing

import io.github.ctorres345.hemisphere.core.data.settings.SettingsRepository
import io.github.ctorres345.hemisphere.core.model.Accent
import io.github.ctorres345.hemisphere.core.model.FaceButtons
import io.github.ctorres345.hemisphere.core.model.LayoutPin
import io.github.ctorres345.hemisphere.core.model.Orientation
import io.github.ctorres345.hemisphere.core.model.Settings
import io.github.ctorres345.hemisphere.core.model.ThemeSetting
import io.github.ctorres345.hemisphere.core.model.ViewMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.io.IOException

/** Settings held in memory. While [failWrites] is true every setter fails, as on a full disk. */
class FakeSettingsRepository(
    initial: Settings = Settings.DEFAULT,
) : SettingsRepository {
    private val state = MutableStateFlow(initial)
    override val settings: Flow<Settings> = state

    var failWrites = false

    override suspend fun setTheme(theme: ThemeSetting) = write { it.copy(theme = theme) }

    override suspend fun setAccent(accent: Accent) = write { it.copy(accent = accent) }

    override suspend fun setFaceButtons(faceButtons: FaceButtons) = write { it.copy(faceButtons = faceButtons) }

    override suspend fun setTrashRetentionDays(days: Int) =
        write {
            it.copy(trashRetentionDays = days.coerceAtLeast(1))
        }

    override suspend fun saved(): Settings = state.value

    override suspend fun setLayoutPin(
        orientation: Orientation,
        pin: LayoutPin,
    ) = write {
        when (orientation) {
            Orientation.Portrait -> it.copy(layoutPinPortrait = pin)
            Orientation.Landscape -> it.copy(layoutPinLandscape = pin)
        }
    }

    override suspend fun setShowHiddenFiles(show: Boolean) = write { it.copy(showHiddenFiles = show) }

    override suspend fun setViewMode(view: ViewMode) = write { it.copy(viewMode = view) }

    private fun write(change: (Settings) -> Settings) {
        if (failWrites) throw IOException("No space left on device")
        state.update(change)
    }
}
