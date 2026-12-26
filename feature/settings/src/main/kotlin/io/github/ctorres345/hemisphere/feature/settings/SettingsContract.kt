package io.github.ctorres345.hemisphere.feature.settings

import io.github.ctorres345.hemisphere.core.designsystem.FaceButtonLayout
import io.github.ctorres345.hemisphere.core.model.Accent
import io.github.ctorres345.hemisphere.core.model.FaceButtons
import io.github.ctorres345.hemisphere.core.model.LayoutPin
import io.github.ctorres345.hemisphere.core.model.Orientation
import io.github.ctorres345.hemisphere.core.model.Settings
import io.github.ctorres345.hemisphere.core.model.ThemeSetting
import io.github.ctorres345.hemisphere.core.model.ViewMode

/**
 * Everything the Settings screen shows: the saved settings, null until they are read.
 *
 * [saveFailed] is the number of the failed save to tell the user about, cleared by
 * [SettingsIntent.SaveErrorShown]. [failedSaves] only grows, so a new failure never has the number of one
 * already shown.
 */
data class SettingsUiState(
    val settings: Settings? = null,
    val saveFailed: Int? = null,
    val failedSaves: Int = 0,
)

/**
 * What the screen reads from the device, not from the saved settings.
 *
 * @param version the app version, shown under About.
 * @param autoFaceButtons the layout Auto picks for the connected pad (Xbox when none is known).
 */
data class SettingsDevice(
    val version: String,
    val autoFaceButtons: FaceButtonLayout = FaceButtonLayout.Xbox,
)

/** The ways out of the Settings screen, which `app` turns into navigation. */
class SettingsExits(
    val onBack: () -> Unit,
    val onOpenLicenses: () -> Unit,
)

/** Everything the Settings screen sends to its ViewModel. Each choice is saved at once. */
sealed interface SettingsIntent {
    data class ThemeChosen(
        val theme: ThemeSetting,
    ) : SettingsIntent

    data class AccentChosen(
        val accent: Accent,
    ) : SettingsIntent

    data class LayoutPinChosen(
        val orientation: Orientation,
        val pin: LayoutPin,
    ) : SettingsIntent

    data class FaceButtonsChosen(
        val faceButtons: FaceButtons,
    ) : SettingsIntent

    data class ViewModeChosen(
        val view: ViewMode,
    ) : SettingsIntent

    data class TrashRetentionChosen(
        val days: Int,
    ) : SettingsIntent

    /** The snackbar finished telling about the failed save [number]. */
    data class SaveErrorShown(
        val number: Int,
    ) : SettingsIntent
}

/** Everything that can change [SettingsUiState]. */
sealed interface SettingsResult {
    /** The saved settings changed, or were read for the first time. */
    data class SettingsLoaded(
        val settings: Settings,
    ) : SettingsResult

    /** A choice could not be written (a full disk, say). */
    data object SaveFailed : SettingsResult

    data class SaveErrorCleared(
        val number: Int,
    ) : SettingsResult
}
