package io.github.ctorres345.hemisphere.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.ctorres345.hemisphere.core.designsystem.SectionHeader
import io.github.ctorres345.hemisphere.core.model.Settings
import io.github.ctorres345.hemisphere.core.model.ViewMode

/** How folders show, and how long Trash keeps what is in it. */
@Composable
internal fun FilesSection(
    settings: Settings,
    onIntent: (SettingsIntent) -> Unit,
) {
    SectionHeader(stringResource(R.string.settings_section_files))
    SettingPicker(
        title = stringResource(R.string.settings_view),
        hint = stringResource(R.string.settings_view_hint),
        choices = ViewMode.entries.map { it to stringResource(it.label()) },
        selected = settings.viewMode,
        onChoose = { onIntent(SettingsIntent.ViewModeChosen(it)) },
    )
    // A value saved outside the choices (a restored backup) still shows, selected.
    val days =
        remember(settings.trashRetentionDays) {
            (TRASH_RETENTION_CHOICES + settings.trashRetentionDays).distinct().sorted()
        }
    SettingPicker(
        title = stringResource(R.string.settings_trash),
        hint = stringResource(R.string.settings_trash_hint),
        choices = days.map { it to pluralStringResource(R.plurals.settings_trash_days, it, it) },
        selected = settings.trashRetentionDays,
        onChoose = { onIntent(SettingsIntent.TrashRetentionChosen(it)) },
    )
}
