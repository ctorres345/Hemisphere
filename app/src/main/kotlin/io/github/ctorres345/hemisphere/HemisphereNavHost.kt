package io.github.ctorres345.hemisphere

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import io.github.ctorres345.hemisphere.core.model.encode
import io.github.ctorres345.hemisphere.core.platform.ShareUriProvider
import io.github.ctorres345.hemisphere.feature.browser.BrowserExits
import io.github.ctorres345.hemisphere.feature.browser.BrowserRoute
import io.github.ctorres345.hemisphere.feature.browser.access.AccessIntent
import io.github.ctorres345.hemisphere.feature.browser.access.AccessPages
import io.github.ctorres345.hemisphere.feature.browser.access.AccessRoute
import io.github.ctorres345.hemisphere.feature.browser.access.AccessViewModel
import io.github.ctorres345.hemisphere.feature.browser.receive.SentFiles
import io.github.ctorres345.hemisphere.feature.editor.EditorRoute
import io.github.ctorres345.hemisphere.feature.editor.EditorViewModel
import io.github.ctorres345.hemisphere.feature.editor.EditorViewModelFactory
import io.github.ctorres345.hemisphere.feature.ftp.FtpRoute
import io.github.ctorres345.hemisphere.feature.settings.SettingsRoute
import io.github.ctorres345.hemisphere.feature.settings.licenses.LicensesRoute
import io.github.ctorres345.hemisphere.feature.trash.TrashRoute

/**
 * The app back stack (architecture §7). It is saved across rotation and process death. Access is
 * the gate: the stack starts on the access screen and moves to Browser once storage access is
 * granted, or once the user picked a folder or went on without access and that can be browsed, whose root
 * is then the home folder. Storage access is read again every time the app comes to the foreground, so
 * revoking it in the system settings puts the access screen back. Each entry gets its own saved state and
 * ViewModel store, so a screen's ViewModel lives while its key is on the stack and is cleared when
 * it is popped. The gate reads the access state through its own [AccessViewModel],
 * which also opens the system page when Places offers storage access.
 *
 * What another app [sent] waits behind the gate for Browser.
 */
@Composable
fun HemisphereNavHost(
    shareUris: ShareUriProvider,
    sent: SentFiles?,
    modifier: Modifier = Modifier,
    accessViewModel: AccessViewModel = hiltViewModel(),
) {
    val access by accessViewModel.state.collectAsStateWithLifecycle()
    AccessPages(launch = access.launch, onIntent = accessViewModel::onIntent)
    BehindAccess(access.canBrowse, access.limitedChosen) { backStack ->
        Screens(
            backStack = backStack,
            shareUris = shareUris,
            sent = sent,
            onGrantStorage = { accessViewModel.onIntent(AccessIntent.GrantClicked) },
            modifier = modifier,
        )
    }
}

/**
 * The back stack, rooted at Browser when the app [canBrowse] and at the access screen when not. Draws nothing
 * while that is not known yet (null), so a start neither flashes the access screen nor drops a restored stack.
 *
 * While the user goes on without storage access ([limitedChosen]), the stack stays when the card they browse is
 * gone or slow to read, also across process death: it often comes back, and Places offers storage access meanwhile.
 */
@Composable
internal fun BehindAccess(
    canBrowse: Boolean?,
    limitedChosen: Boolean,
    content: @Composable (NavBackStack<NavKey>) -> Unit,
) {
    var stays by rememberSaveable { mutableStateOf(false) }
    if (canBrowse == null) return
    // Browsing without that choice means that storage access is granted: taking it away later closes the browser.
    SideEffect { if (canBrowse) stays = limitedChosen }
    val gate: NavKey = if (canBrowse || stays) BrowserKey else AccessKey
    val backStack = rememberNavBackStack(gate)
    LaunchedEffect(gate) {
        // The gate is the stack's root: Settings opened over Browser stays after a restore.
        if (backStack.firstOrNull() != gate) {
            backStack.clear()
            backStack.add(gate)
        }
    }
    content(backStack)
}

@Composable
private fun Screens(
    backStack: NavBackStack<NavKey>,
    shareUris: ShareUriProvider,
    sent: SentFiles?,
    onGrantStorage: () -> Unit,
    modifier: Modifier = Modifier,
) {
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
                        sent = sent,
                        exits = browserExits(backStack, onGrantStorage),
                    )
                }
                entry<EditorKey> { key ->
                    EditorRoute(
                        viewModel =
                            hiltViewModel<EditorViewModel, EditorViewModelFactory> { it.create(key.file) },
                        onClose = { backStack.close(key) },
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
                entry<FtpKey> {
                    FtpRoute(
                        viewModel = hiltViewModel(),
                        onBack = { backStack.close(FtpKey) },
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

/** The screens that the browser opens. */
private fun browserExits(
    backStack: MutableList<NavKey>,
    onGrantStorage: () -> Unit,
) = BrowserExits(
    onOpenTrash = { backStack.open(TrashKey) },
    onOpenFtp = { backStack.open(FtpKey) },
    onOpenSettings = { backStack.open(SettingsKey) },
    onEditText = { file -> backStack.open(EditorKey(file.encode())) },
    onGrantStorage = onGrantStorage,
)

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
