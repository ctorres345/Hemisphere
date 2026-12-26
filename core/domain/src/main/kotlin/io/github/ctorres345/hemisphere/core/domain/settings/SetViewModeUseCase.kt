package io.github.ctorres345.hemisphere.core.domain.settings

import io.github.ctorres345.hemisphere.core.data.settings.SettingsRepository
import io.github.ctorres345.hemisphere.core.model.ViewMode
import javax.inject.Inject

/** Saves how folders show that the user chose no view for. */
class SetViewModeUseCase
    @Inject
    constructor(
        private val settings: SettingsRepository,
    ) {
        suspend operator fun invoke(view: ViewMode) = settings.setViewMode(view)
    }
