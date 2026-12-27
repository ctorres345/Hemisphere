package io.github.ctorres345.hemisphere.feature.browser

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ctorres345.hemisphere.core.designsystem.FilledButton
import io.github.ctorres345.hemisphere.core.designsystem.GrayButton
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSnackbarHost
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.leavesUpTo
import io.github.ctorres345.hemisphere.core.designsystem.returnFocus
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.Orientation
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.platform.ShareUriProvider
import io.github.ctorres345.hemisphere.feature.browser.bookmarks.BookmarkDialogHost
import io.github.ctorres345.hemisphere.feature.browser.delete.DeleteDialogHost
import io.github.ctorres345.hemisphere.feature.browser.details.DetailsSheetHost
import io.github.ctorres345.hemisphere.feature.browser.edit.OpenEditor
import io.github.ctorres345.hemisphere.feature.browser.gamepad.BrowserGamepad
import io.github.ctorres345.hemisphere.feature.browser.layout.BrowserWindow
import io.github.ctorres345.hemisphere.feature.browser.layout.Panes
import io.github.ctorres345.hemisphere.feature.browser.open.OpenInOtherApp
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.password.PasswordDialogHost
import io.github.ctorres345.hemisphere.feature.browser.places.FocusWhenListed
import io.github.ctorres345.hemisphere.feature.browser.places.PlaceChoice
import io.github.ctorres345.hemisphere.feature.browser.places.PlacesDrawer
import io.github.ctorres345.hemisphere.feature.browser.places.PlacesRail
import io.github.ctorres345.hemisphere.feature.browser.places.PlacesShown
import io.github.ctorres345.hemisphere.feature.browser.places.PlacesUi
import io.github.ctorres345.hemisphere.feature.browser.places.RailActions
import io.github.ctorres345.hemisphere.feature.browser.places.rememberOnChoice
import io.github.ctorres345.hemisphere.feature.browser.places.rememberPlacesShown
import io.github.ctorres345.hemisphere.feature.browser.places.rememberPlacesUi
import io.github.ctorres345.hemisphere.feature.browser.receive.BackCancelsReceive
import io.github.ctorres345.hemisphere.feature.browser.receive.ReceiveFiles
import io.github.ctorres345.hemisphere.feature.browser.receive.SentFiles
import io.github.ctorres345.hemisphere.feature.browser.receive.waitingFiles
import io.github.ctorres345.hemisphere.feature.browser.rename.NameDialogHost
import io.github.ctorres345.hemisphere.feature.browser.selection.handlesBack
import io.github.ctorres345.hemisphere.feature.browser.selection.selecting
import io.github.ctorres345.hemisphere.feature.browser.selection.selectionSummary
import io.github.ctorres345.hemisphere.feature.browser.share.OpenShareSheet
import io.github.ctorres345.hemisphere.feature.browser.tabs.rememberOnPaneIntent

/** The Browser screen bound to its ViewModel. The only composable that sees the ViewModel. [sent] is to be saved. */
@Composable
fun BrowserRoute(
    viewModel: BrowserViewModel,
    shareUris: ShareUriProvider,
    exits: BrowserExits,
    modifier: Modifier = Modifier,
    sent: SentFiles? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    OpenInOtherApp(state.opening, shareUris, viewModel::onIntent)
    OpenShareSheet(state.sharing, shareUris, viewModel::onIntent)
    OpenEditor(state.editing, exits.onEditText, onOpened = { viewModel.onIntent(BrowserIntent.EditorOpened) })
    ReceiveFiles(state.received, sent, viewModel::onIntent)
    BrowserScreen(
        state = state,
        onIntent = viewModel::onIntent,
        modifier = modifier,
        exits = exits,
    )
}

/**
 * Stateless: state in, intents out. Single shows the active pane; Dual shows both side by side, and
 * the toggle, in the top bar or the rail, switches between them. System back clears the active pane's
 * selection, else closes its search, else pops its history; at its root folder the system handles back
 * (architecture §7).
 * Places is a drawer in Single and a rail in Dual (design-system §9).
 */
@Composable
fun BrowserScreen(
    state: BrowserUiState,
    onIntent: (BrowserIntent) -> Unit,
    modifier: Modifier = Modifier,
    exits: BrowserExits = BrowserExits(),
) {
    val paneId = state.shell.activePane
    val tab = state.panes[paneId]?.tab
    val dual = state.shell.layout == PaneLayout.Dual
    ReportWindow(onIntent)
    ReportLifecycle(onIntent)
    // Single shows the selection in the app bar and the action bar; Dual in the active pane's header.
    val singleSelection =
        remember(tab?.listing, tab?.search?.results, tab?.selection, dual) {
            tab?.takeIf { !dual && it.selecting }?.selectionSummary()
        }
    val snackbars = remember { SnackbarHostState() }
    var messageHeight by remember { mutableIntStateOf(0) }
    ShowMessage(state.message, snackbars, onIntent)
    val placesUi = rememberPlacesUi(dual)
    val activePane = placesUi.panes.getValue(paneId)
    val onPaneIntent = rememberOnPaneIntent(paneId, state.panes[paneId], activePane, onIntent)
    val onChoice = rememberOnChoice(placesUi, paneId, onIntent, exits)
    // Back clears a selection first, so it stays in the app at a root folder too.
    BackHandler(enabled = tab?.handlesBack == true) { onPaneIntent(PaneIntent.Back) }
    BackCancelsReceive(state.waitingFiles != null && tab?.handlesBack != true, onIntent)
    if (tab != null) FocusWhenListed(tab, activePane, ifNoRows = placesUi.button.takeIf { !dual })
    BrowserGamepad(
        state,
        placesUi.panes,
        listsCovered = placesUi.drawerOpen || placesUi.railTapped,
        onIntent = onIntent,
    )
    val places = rememberPlacesShown(state)
    Box(modifier.fillMaxSize().returnFocus(dual || !placesUi.drawerOpen, activePane::takeBackFocus)) {
        Scaffold(
            // safeDrawing, not Material's systemBars default, keeps text clear of a side camera cutout.
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = { ScreenTopBar(state, placesUi, singleSelection, onPaneIntent, onIntent) },
            snackbarHost = {
                HemisphereSnackbarHost(
                    snackbars,
                    Modifier.onSizeChanged { messageHeight = it.height }.leavesUpTo(activePane.focus),
                )
            },
            bottomBar = {
                if (tab != null) BrowserBottomBar(state, tab, singleSelection, onPaneIntent, onIntent)
            },
        ) { padding ->
            Box(Modifier.padding(padding).consumeWindowInsets(padding)) {
                RailAndPanes(state, RailLook(placesUi, places, messageHeight), onChoice, onIntent)
            }
        }
        if (!dual) PlacesDrawer(placesUi, places, onChoice)
        NameDialogHost(state, onIntent)
        BookmarkDialogHost(state.bookmarks.renaming, onIntent)
        DeleteDialogHost(state.deleting, onIntent)
        PasswordDialogHost(state.passwords.prompt, onIntent)
        DetailsSheetHost(state, onIntent)
    }
}

/** What the rail and the panes are drawn from beside the state. The message is [messageHeight] pixels high. */
private class RailLook(
    val ui: PlacesUi,
    val places: PlacesShown,
    val messageHeight: Int,
)

/** The panes, beside the Places rail in Dual. On a gamepad they end above the message. */
@Composable
private fun RailAndPanes(
    state: BrowserUiState,
    look: RailLook,
    onChoice: (PlaceChoice) -> Unit,
    onIntent: (BrowserIntent) -> Unit,
) {
    val dual = state.shell.layout == PaneLayout.Dual
    val placesUi = look.ui
    val activePane = placesUi.panes.getValue(state.shell.activePane)
    if (dual) {
        val actions =
            remember(onChoice, onIntent, activePane) {
                RailActions(
                    onChoice = onChoice,
                    onExpanded = { onIntent(BrowserIntent.PlacesShown) },
                    onLeave = activePane::takeBackFocus,
                )
            }
        PlacesRail(
            ui = placesUi,
            shown = look.places,
            actions = actions,
            modifier = Modifier.zIndex(1f),
        )
    }
    val besideRail = if (dual) Modifier.padding(start = HemisphereSizes.rail) else Modifier
    // A row behind the message would hide the focus, and the D-pad finds Undo only below the row.
    val covered = if (LocalInputMode.current.showsFocus) look.messageHeight else 0
    val aboveMessage = Modifier.padding(bottom = with(LocalDensity.current) { covered.toDp() })
    Panes(state, onIntent, placesUi.panes, besideRail.then(aboveMessage))
}

/** Tells the ViewModel the window's width and orientation, on start and whenever they change. */
@Composable
private fun ReportWindow(onIntent: (BrowserIntent) -> Unit) {
    val widthPx = LocalWindowInfo.current.containerSize.width
    val width = with(LocalDensity.current) { widthPx.toDp() }
    val orientation =
        if (LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            Orientation.Landscape
        } else {
            Orientation.Portrait
        }
    val currentOnIntent by rememberUpdatedState(onIntent)
    LaunchedEffect(width, orientation) {
        // Before the first measure the width reads 0: wait for the real one instead of flashing Single.
        if (widthPx > 0) currentOnIntent(BrowserIntent.WindowChanged(BrowserWindow(width, orientation)))
    }
}

/**
 * What a tab is drawn from beside its state: the [volumes], and whether its folder is [bookmarked] and it is
 * [closable], as the only tab of a pane is not.
 */
internal data class TabLook(
    val volumes: List<Volume> = emptyList(),
    val bookmarked: Boolean = false,
    val closable: Boolean = false,
)

/** A bookmarked folder that is gone offers to remove its bookmark. */
@Composable
internal fun TabContent(
    tab: TabState,
    onIntent: (PaneIntent) -> Unit,
    modifier: Modifier = Modifier,
    position: ListPosition = remember { ListPosition() },
    look: TabLook = TabLook(),
) {
    val listing = tab.listing
    val error = tab.error
    val search = tab.search
    when {
        tab.lock.locked -> {
            WithoutRows(modifier) {
                Icon(
                    painter = painterResource(R.drawable.ic_lock),
                    contentDescription = null,
                    tint = HemisphereTheme.colors.textSecondary,
                )
                WhyNoRows(
                    text = stringResource(R.string.browser_locked_folder),
                    body = stringResource(R.string.browser_locked_folder_reason),
                )
            }
        }

        tab.isLoading -> {
            Centered(modifier) { CircularProgressIndicator() }
        }

        tab.rows.isEmpty() && search != null -> {
            NothingFound(search, modifier)
        }

        tab.rows.isEmpty() && error != null -> {
            val onRemove =
                {
                    onIntent(
                        PaneIntent.RemoveBookmark,
                    )
                }.takeIf { look.bookmarked && error == FsError.NotFound }
            Centered(modifier) {
                ErrorMessage(
                    error = error,
                    onRetry = { onIntent(PaneIntent.Retry) },
                    onRemoveBookmark = onRemove,
                    onEnterPassword = { onIntent(PaneIntent.EnterPassword) },
                )
            }
        }

        tab.rows.isEmpty() -> {
            if (listing.hiddenLeftOut > 0) {
                WithoutRows(modifier) {
                    WhyNoRows(
                        text = stringResource(R.string.browser_only_hidden),
                        body = stringResource(R.string.browser_only_hidden_hint),
                    )
                }
            } else {
                EmptyFolder(tab, onIntent, position.newFolder, modifier)
            }
        }

        else -> {
            // A new list state for each tab and each visit to a folder or a search, so a scroll anchor is restored
            // once per visit.
            key(tab.id, tab.folder.key, search != null) {
                EntryList(tab, onIntent = onIntent, modifier = modifier, position = position, volumes = look.volumes)
            }
        }
    }
}

@Composable
internal fun ErrorMessage(
    error: FsError,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onRemoveBookmark: (() -> Unit)? = null,
    onEnterPassword: () -> Unit = {},
) {
    val retry = remember { FocusRequester() }
    Column(
        modifier = modifier.padding(HemisphereSpacing.l),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.s),
    ) {
        Text(
            text = stringResource(error.messageRes()),
            style = HemisphereTheme.typography.body,
            color = HemisphereTheme.colors.textSecondary,
            textAlign = TextAlign.Center,
        )
        if (error.canRetry()) {
            GrayButton(stringResource(R.string.browser_retry), onRetry, Modifier.focusRequester(retry))
        }
        if (error == FsError.PasswordNeeded) {
            FilledButton(stringResource(R.string.browser_enter_password), onEnterPassword)
        }
        if (onRemoveBookmark != null) {
            GrayButton(
                text = stringResource(R.string.bookmark_remove),
                onClick = {
                    // This button goes with the bookmark, and must not take the focus with it.
                    retry.requestFocus()
                    onRemoveBookmark()
                },
            )
        }
    }
}

@Composable
private fun Centered(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}

/** The user-facing message for each error. Raw exception text never reaches the screen (architecture §3). */
@StringRes
internal fun FsError.messageRes(): Int =
    when (this) {
        FsError.NotFound -> R.string.browser_error_not_found
        FsError.AccessDenied -> R.string.browser_error_access_denied
        FsError.VolumeUnavailable -> R.string.browser_error_volume_unavailable
        FsError.Offline, FsError.Timeout, FsError.AuthRequired -> R.string.browser_error_unreachable
        FsError.Damaged -> R.string.browser_error_damaged
        FsError.Unsupported -> R.string.browser_error_unsupported
        FsError.Unsafe -> R.string.browser_error_unsafe
        FsError.PasswordNeeded -> R.string.browser_error_password_needed
        FsError.PasswordNotSupported -> R.string.browser_error_password_not_supported
        FsError.TooMuchMemory -> R.string.browser_error_too_much_memory
        FsError.InternalStorageFull -> R.string.browser_error_internal_storage_full
        else -> R.string.browser_error_generic
    }

/** Errors that a second try can fix. */
internal fun FsError.canRetry(): Boolean = this !in LASTING_ERRORS

/** Whether the message of this error has a button to go on with. */
internal fun FsError.hasButton(): Boolean = canRetry() || this == FsError.PasswordNeeded

private val LASTING_ERRORS =
    setOf(
        FsError.InvalidName,
        FsError.Unsupported,
        FsError.Damaged,
        FsError.Unsafe,
        FsError.PasswordNeeded,
        FsError.PasswordNotSupported,
    )
