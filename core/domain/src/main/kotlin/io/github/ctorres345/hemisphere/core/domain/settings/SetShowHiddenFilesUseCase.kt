package io.github.ctorres345.hemisphere.core.domain.settings

import io.github.ctorres345.hemisphere.core.data.settings.SettingsRepository
import javax.inject.Inject

/** Saves whether folders show their hidden files, for the whole app. */
class SetShowHiddenFilesUseCase
    @Inject
    constructor(
        private val settings: SettingsRepository,
    ) {
        suspend operator fun invoke(show: Boolean) = settings.setShowHiddenFiles(show)
    }
