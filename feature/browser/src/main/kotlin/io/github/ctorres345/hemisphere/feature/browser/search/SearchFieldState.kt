package io.github.ctorres345.hemisphere.feature.browser.search

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.ctorres345.hemisphere.feature.browser.R
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneHandle
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState

/**
 * What the search field shows: the search of [tab] in the folder [name], null at a root without a name. [pane] is where
 * its results are. The field takes the focus when a search opens in the [active] pane.
 */
internal class SearchFieldState(
    val tab: TabState,
    val name: String?,
    val pane: PaneHandle,
    val active: Boolean = true,
) {
    /** What the field searches: shown while it is empty, and its name for TalkBack. */
    val label: String
        @Composable get() =
            if (tab.search?.everywhere == true) {
                stringResource(R.string.search_in_all)
            } else {
                stringResource(R.string.search_in_folder, name ?: stringResource(R.string.browser_home))
            }
}
