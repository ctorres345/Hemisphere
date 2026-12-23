package io.github.ctorres345.hemisphere.feature.browser

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSnackbarHost
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.leavesUpTo
import io.github.ctorres345.hemisphere.core.designsystem.returnFocusTo
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.Orientation
import io.github.ctorres345.hemisphere.core.platform.ShareUriProvider
import io.github.ctorres345.hemisphere.feature.browser.delete.DeleteDialogHost
import io.github.ctorres345.hemisphere.feature.browser.layout.BrowserWindow
import io.github.ctorres345.hemisphere.feature.browser.layout.PaneLayout
import io.github.ctorres345.hemisphere.feature.browser.layout.Panes
import io.github.ctorres345.hemisphere.feature.browser.open.OpenInOtherApp
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.places.FocusWhenListed
import io.github.ctorres345.hemisphere.feature.browser.places.PlacesDrawer
import io.github.ctorres345.hemisphere.feature.browser.places.PlacesRail
import io.github.ctorres345.hemisphere.feature.browser.places.rememberOnChoice
import io.github.ctorres345.hemisphere.feature.browser.places.rememberPlacesUi
import io.github.ctorres345.hemisphere.feature.browser.rename.NameDialogHost
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionTopBar
import io.github.ctorres345.hemisphere.feature.browser.selection.handlesBack
import io.github.ctorres345.hemisphere.feature.browser.selection.selecting
import io.github.ctorres345.hemisphere.feature.browser.selection.selectionSummary

/** The Browser screen bound to its ViewModel. The only composable that sees the ViewModel. */
@Composable
fun BrowserRoute(
    viewModel: BrowserViewModel,
    shareUris: ShareUriProvider,
    onOpenTrash: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    OpenInOtherApp(state.opening, shareUris, viewModel::onIntent)
    BrowserScreen(
        state = state,
        onIntent = viewModel::onIntent,
        modifier = modifier,
        onOpenTrash = onOpenTrash,
        onOpenSettings = onOpenSettings,
    )
}

/**
 * Stateless: state in, intents out. Single shows the active pane; Dual shows both side by side, and
 * the toolbar toggle switches between them. System back clears the active pane's selection, else pops
 * its history; at its root folder with nothing selected the system handles back (architecture §7).
 * Places is a drawer in Single and a rail in Dual (design-system §9).
 */
@Composable
fun BrowserScreen(
    state: BrowserUiState,
    onIntent: (BrowserIntent) -> Unit,
    modifier: Modifier = Modifier,
    onOpenTrash: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
) {
    val paneId = state.shell.activePane
    val tab = state.panes[paneId]?.tab
    val dual = state.shell.layout == PaneLayout.Dual
    val onPaneIntent: (PaneIntent) -> Unit = remember(paneId, onIntent) { { onIntent(BrowserIntent.Pane(paneId, it)) } }
    ReportWindow(onIntent)
    ReportResume(onIntent)
    // Back clears a selection first, so it stays in the app at a root folder too.
    BackHandler(enabled = tab?.handlesBack == true) { onPaneIntent(PaneIntent.Back) }
    // Single shows the selection in the app bar and the action bar; Dual in the active pane's header.
    val singleSelection =
        remember(tab?.listing, tab?.selection, dual) { tab?.takeIf { !dual && it.selecting }?.selectionSummary() }
    val snackbars = remember { SnackbarHostState() }
    ShowMessage(state.message, snackbars, onIntent)
    val placesUi = rememberPlacesUi(dual)
    val activePane = placesUi.panes.getValue(paneId)
    val onChoice = rememberOnChoice(placesUi, paneId, onIntent, onOpenTrash, onOpenSettings)
    if (tab != null) FocusWhenListed(tab, activePane, ifNoRows = placesUi.button.takeIf { !dual })
    val onPlacesShown = { onIntent(BrowserIntent.PlacesShown) }
    val volume = tab?.folder?.volume
    Box(modifier.fillMaxSize().returnFocusTo(activePane.focus, enabled = dual || !placesUi.drawerOpen)) {
        Scaffold(
            // safeDrawing, not Material's systemBars default, keeps text clear of a side camera cutout.
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                val name = tab?.folder?.let(state::nameOf)
                if (singleSelection != null) {
                    SelectionTopBar(singleSelection, name, onPaneIntent)
                } else {
                    val onOpenPlaces = {
                        placesUi.drawerOpen = true
                        onPlacesShown()
                    }
                    BrowserTopBar(
                        name = name,
                        dual = dual,
                        places = { OpenPlacesButton(onOpenPlaces, Modifier.focusRequester(placesUi.button)) },
                        actions = { TopBarActions(tab, dual, onPaneIntent) { onIntent(BrowserIntent.ToggleLayout) } },
                    )
                }
            },
            snackbarHost = { HemisphereSnackbarHost(snackbars, Modifier.leavesUpTo(activePane.focus)) },
            bottomBar = {
                if (tab != null && !dual) SingleBottomBar(state, tab, singleSelection, onPaneIntent, onIntent)
            },
        ) { padding ->
            Box(Modifier.padding(padding).consumeWindowInsets(padding)) {
                if (dual) {
                    val overPanes = Modifier.zIndex(1f)
                    PlacesRail(state.places, volume, onChoice, onExpanded = onPlacesShown, modifier = overPanes)
                }
                val besideRail = if (dual) Modifier.padding(start = HemisphereSizes.rail) else Modifier
                Panes(state, onIntent, placesUi.panes, besideRail)
            }
        }
        if (!dual) PlacesDrawer(placesUi, state.places, volume, onChoice)
        NameDialogHost(state, onIntent)
        DeleteDialogHost(state.deleting, onIntent)
    }
}

/** Tells the ViewModel each time the screen resumes, so a folder that cannot be watched is read again. */
@Composable
private fun ReportResume(onIntent: (BrowserIntent) -> Unit) {
    val currentOnIntent by rememberUpdatedState(onIntent)
    LifecycleResumeEffect(Unit) {
        currentOnIntent(BrowserIntent.Resumed)
        onPauseOrDispose {}
    }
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

@Composable
internal fun TabContent(
    tab: TabState,
    onIntent: (PaneIntent) -> Unit,
    modifier: Modifier = Modifier,
    position: ListPosition = remember { ListPosition() },
) {
    val listing = tab.listing
    val error = listing.error
    when {
        tab.lock.locked -> {
            CenteredText(
                text = stringResource(R.string.browser_locked_folder),
                modifier = modifier,
                icon = R.drawable.ic_lock,
                body = stringResource(R.string.browser_locked_folder_reason),
            )
        }

        listing.entries.isEmpty() && !listing.complete -> {
            Centered(modifier) { CircularProgressIndicator() }
        }

        listing.entries.isEmpty() && error != null -> {
            Centered(modifier) { ErrorMessage(error, onRetry = { onIntent(PaneIntent.Retry) }) }
        }

        listing.entries.isEmpty() -> {
            CenteredText(stringResource(R.string.browser_empty_folder), modifier)
        }

        else -> {
            // A new list state for each visit to a folder, so a scroll anchor is restored once per visit.
            key(tab.folder.key) {
                EntryList(tab, onIntent = onIntent, modifier = modifier, position = position)
            }
        }
    }
}

/** The prototype's .empty: a centred block at the top of the list, with an optional [icon] above and [body] below. */
@Composable
private fun CenteredText(
    text: String,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    body: String? = null,
) {
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(vertical = HemisphereSpacing.xxl, horizontal = HemisphereSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.s),
    ) {
        if (icon != null) {
            Icon(painterResource(icon), contentDescription = null, tint = HemisphereTheme.colors.textSecondary)
        }
        Text(
            text = text,
            style = HemisphereTheme.typography.heading,
            color = HemisphereTheme.colors.textPrimary,
            textAlign = TextAlign.Center,
        )
        if (body != null) {
            Text(
                text = body,
                style = HemisphereTheme.typography.body,
                color = HemisphereTheme.colors.textSecondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
internal fun ErrorMessage(
    error: FsError,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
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
            // The prototype's plain .btn: outlined in border.strong, row radius.
            OutlinedButton(
                onClick = onRetry,
                shape = HemisphereShapes.row,
                border = BorderStroke(HemisphereSizes.border, HemisphereTheme.colors.borderStrong),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = HemisphereTheme.colors.textPrimary),
                contentPadding = PaddingValues(horizontal = HemisphereSpacing.l),
            ) { Text(stringResource(R.string.browser_retry)) }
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
        else -> R.string.browser_error_generic
    }

/** Errors that a second try can fix. */
internal fun FsError.canRetry(): Boolean = this != FsError.InvalidName && this != FsError.Unsupported
