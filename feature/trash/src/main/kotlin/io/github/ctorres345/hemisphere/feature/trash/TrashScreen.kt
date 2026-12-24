package io.github.ctorres345.hemisphere.feature.trash

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ctorres345.hemisphere.core.designsystem.DangerAction
import io.github.ctorres345.hemisphere.core.designsystem.DangerDialog
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSnackbarHost
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.returnFocusTo
import io.github.ctorres345.hemisphere.core.designsystem.showOnce
import io.github.ctorres345.hemisphere.core.model.Orientation
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.core.model.layoutFor

/** The Trash screen bound to its ViewModel. The only composable that sees the ViewModel. */
@Composable
fun TrashRoute(
    viewModel: TrashViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    TrashScreen(state, viewModel::onIntent, onBack, modifier)
}

/**
 * Stateless: state in, intents out. An app bar with Back and Empty Trash over the items, grouped by volume.
 * While selecting, the app bar shows the count; Restore and Delete forever sit in a bar at the bottom in
 * Single and in the app bar in Dual (design-system §10). System back clears the selection first.
 */
@Composable
fun TrashScreen(
    state: TrashUiState,
    onIntent: (TrashIntent) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(enabled = state.selecting) { onIntent(TrashIntent.ClearSelection) }
    val snackbars = remember { SnackbarHostState() }
    ShowMessage(state.message, snackbars, onIntent)
    val list = remember { FocusRequester() }
    val back = remember { FocusRequester() }
    val focusTarget = if (state.items.isEmpty()) back else list
    val ready = state.groups != null && state.settings != null
    if (ready) FocusOnStart(focusTarget)
    BoxWithConstraints(modifier.fillMaxSize().returnFocusTo(focusTarget, enabled = ready)) {
        val wide = maxWidth >= HemisphereSizes.dualMinWidth
        val dual = state.settings?.let { layoutFor(it.pinFor(currentOrientation()), wide) == PaneLayout.Dual }
        val actionsInTopBar = dual == true && wide
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = { dual?.let { TrashTopBar(state, TopBarLayout(it, actionsInTopBar), onIntent, onBack, back) } },
            snackbarHost = { HemisphereSnackbarHost(snackbars) },
            bottomBar = { if (state.selecting && !actionsInTopBar) TrashActionBar(state, onIntent) },
        ) { padding ->
            val content = Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize()
            when {
                state.groups == null || dual == null -> {}

                state.items.isEmpty() -> {
                    EmptyState(content)
                }

                else -> {
                    TrashList(state.groups, state.selection, onIntent, content.focusRequester(list))
                }
            }
        }
    }
    ConfirmDialog(state, onIntent)
}

@Composable
private fun currentOrientation(): Orientation =
    if (LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE) {
        Orientation.Landscape
    } else {
        Orientation.Portrait
    }

/** With a gamepad or a keyboard, focus starts on the first item, or on Back when Trash is empty. */
@Composable
private fun FocusOnStart(target: FocusRequester) {
    val showsFocus = LocalInputMode.current.showsFocus
    LaunchedEffect(Unit) {
        withFrameNanos {}
        if (showsFocus) target.requestFocus()
    }
}

@Composable
private fun ConfirmDialog(
    state: TrashUiState,
    onIntent: (TrashIntent) -> Unit,
) {
    val confirm = state.confirm ?: return
    val emptying = confirm is TrashConfirm.EmptyTrash
    DangerDialog(
        title = stringResource(if (emptying) R.string.trash_empty_title else R.string.trash_delete_title),
        text = deleteText(state.confirmItems.summary()),
        action =
            DangerAction(
                label = stringResource(if (emptying) R.string.trash_empty else R.string.trash_delete_forever),
                icon = R.drawable.ic_delete,
                onClick = { onIntent(TrashIntent.Confirm) },
            ),
        onDismiss = { onIntent(TrashIntent.Dismiss) },
    )
}

@Composable
private fun EmptyState(modifier: Modifier = Modifier) {
    Column(
        modifier =
            modifier
                .verticalScroll(rememberScrollState())
                .padding(vertical = HemisphereSpacing.xxl, horizontal = HemisphereSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.s),
    ) {
        Icon(
            painterResource(R.drawable.ic_delete),
            contentDescription = null,
            tint = HemisphereTheme.colors.textSecondary,
        )
        Text(
            text = stringResource(R.string.trash_is_empty),
            style = HemisphereTheme.typography.heading,
            color = HemisphereTheme.colors.textPrimary,
            textAlign = TextAlign.Center,
        )
    }
}

/** Shows [message] in the snackbar, in place of the one showing, and tells the ViewModel when it is done. */
@Composable
private fun ShowMessage(
    message: TrashMessage?,
    snackbars: SnackbarHostState,
    onIntent: (TrashIntent) -> Unit,
) {
    val shown = message ?: return
    val text =
        when (shown.kind) {
            TrashMessage.Kind.InUse -> stringResource(R.string.trash_in_use)
            TrashMessage.Kind.SomeInUse -> stringResource(R.string.trash_some_in_use)
            TrashMessage.Kind.NotSaved -> stringResource(R.string.trash_failed)
        }
    val currentOnIntent by rememberUpdatedState(onIntent)
    val context = LocalContext.current
    LaunchedEffect(shown.id) {
        snackbars.showOnce(context, text) { currentOnIntent(TrashIntent.MessageShown(shown.id)) }
    }
}
