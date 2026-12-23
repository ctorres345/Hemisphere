package io.github.ctorres345.hemisphere.feature.browser.rename

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.feature.browser.BrowserMenu
import io.github.ctorres345.hemisphere.feature.browser.MenuItem
import io.github.ctorres345.hemisphere.feature.browser.R
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.rememberMenuOpen

/**
 * The button that opens [tab]'s More menu: in the app bar in Single, in each pane's header in Dual. Nothing
 * can be put in a folder Android keeps private, so it has no button. It steps down when its pane is not the
 * [active] one.
 */
@Composable
internal fun PaneMenuButton(
    tab: TabState,
    onIntent: (PaneIntent) -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = true,
) {
    if (tab.lock.locked) return
    val colors = HemisphereTheme.colors
    var open by rememberMenuOpen(tab.folder)
    Box {
        IconButton(onClick = { open = true }, modifier = modifier.focusRing()) {
            Icon(
                painter = painterResource(R.drawable.ic_more),
                contentDescription = stringResource(R.string.pane_menu),
                tint = if (active) colors.textSecondary else colors.textTertiary,
            )
        }
        BrowserMenu(expanded = open, onDismiss = { open = false }) {
            val suggestion = stringResource(R.string.new_folder)
            MenuItem(R.string.new_folder, R.drawable.ic_new_folder) {
                open = false
                onIntent(PaneIntent.NewFolder(from = tab.folder, suggestion = suggestion))
            }
        }
    }
}
