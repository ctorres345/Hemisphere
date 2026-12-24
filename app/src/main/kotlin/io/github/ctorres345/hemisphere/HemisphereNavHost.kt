package io.github.ctorres345.hemisphere

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import io.github.ctorres345.hemisphere.core.model.StorageAccessState
import io.github.ctorres345.hemisphere.core.platform.ShareUriProvider
import io.github.ctorres345.hemisphere.feature.browser.BrowserRoute
import io.github.ctorres345.hemisphere.feature.browser.access.AccessRoute
import io.github.ctorres345.hemisphere.feature.browser.access.AccessViewModel
import io.github.ctorres345.hemisphere.feature.settings.SettingsRoute
import io.github.ctorres345.hemisphere.feature.settings.licenses.LicensesRoute
import io.github.ctorres345.hemisphere.feature.trash.TrashRoute

/**
 * The app back stack (architecture §7). It is saved across rotation and process death. Access is
 * the gate: the stack starts on the access screen and moves to Browser once storage access is
 * granted, or once a folder granted by hand ("Pick a folder instead") can be browsed, whose root is
 * then the home folder. Storage access is read again every time the app comes to the foreground, so
 * revoking it in the system settings puts the access screen back. Each entry gets its own saved state and
 * ViewModel store, so a screen's ViewModel lives while its key is on the stack and is cleared when
 * it is popped. The gate reads the access state through its own [AccessViewModel].
 */
@Composable
fun HemisphereNavHost(
    shareUris: ShareUriProvider,
    modifier: Modifier = Modifier,
    accessViewModel: AccessViewModel = hiltViewModel(),
) {
    val access by accessViewModel.state.collectAsStateWithLifecycle()
    val gate: NavKey = if (access.access == StorageAccessState.Granted || access.folderReady) BrowserKey else AccessKey
    val backStack = rememberNavBackStack(gate)
    LaunchedEffect(gate) {
        // The gate is the stack's root: Settings opened over Browser stays after a restore.
        if (backStack.firstOrNull() != gate) {
            backStack.clear()
            backStack.add(gate)
        }
    }
    NavDisplay(
        backStack = backStack,
        modifier = modifier,
        onBack = { backStack.removeLastOrNull() },
        entryDecorators =
            listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator(),
            ),
        entryProvider =
            entryProvider {
                entry<AccessKey> { AccessRoute(viewModel = hiltViewModel()) }
                entry<BrowserKey> {
                    BrowserRoute(
                        viewModel = hiltViewModel(),
                        shareUris = shareUris,
                        onOpenTrash = { backStack.open(TrashKey) },
                        onOpenSettings = { backStack.open(SettingsKey) },
                    )
                }
                entry<SettingsKey> {
                    SettingsRoute(
                        viewModel = hiltViewModel(),
                        onBack = { backStack.close(SettingsKey) },
                        onOpenLicenses = { backStack.open(LicensesKey, over = SettingsKey) },
                    )
                }
                entry<LicensesKey> {
                    LicensesRoute(
                        viewModel = hiltViewModel(),
                        onBack = { backStack.close(LicensesKey) },
                    )
                }
                entry<TrashKey> {
                    TrashRoute(
                        viewModel = hiltViewModel(),
                        onBack = { backStack.close(TrashKey) },
                    )
                }
            },
    )
}

/** Opens [key] over the screen it is opened from. A second press during the transition must not stack a second one. */
private fun MutableList<NavKey>.open(
    key: NavKey,
    over: NavKey = BrowserKey,
) {
    if (lastOrNull() == over) add(key)
}

/** Closes [key]. A second press while it leaves must not pop the screen below too. */
private fun MutableList<NavKey>.close(key: NavKey) {
    if (lastOrNull() == key) removeLastOrNull()
}
