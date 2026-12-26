package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.data.settings.SettingsRepository
import io.github.ctorres345.hemisphere.core.model.Listing
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Whether the user shows hidden files: now, then each time that changes. */
internal fun SettingsRepository.observeShowHidden(): Flow<Boolean> =
    settings.map { it.showHiddenFiles }.distinctUntilChanged()

/** This listing with its hidden entries when [showsHidden], else without them. */
internal fun Listing.showing(showsHidden: Boolean): Listing {
    val shown = if (showsHidden || entries.none { it.isHidden }) entries else entries.filterNot { it.isHidden }
    return copy(entries = shown, showsHidden = showsHidden, hiddenLeftOut = entries.size - shown.size)
}
