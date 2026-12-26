package io.github.ctorres345.hemisphere.feature.editor

import android.content.res.Configuration
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ctorres345.hemisphere.core.designsystem.ButtonHintFooter
import io.github.ctorres345.hemisphere.core.designsystem.ButtonHints
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSnackbarHost
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.LocalFaceButtonLayout
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.returnFocus
import io.github.ctorres345.hemisphere.core.designsystem.showOnce
import io.github.ctorres345.hemisphere.core.input.GamepadAction
import io.github.ctorres345.hemisphere.core.input.OnGamepadAction
import io.github.ctorres345.hemisphere.core.model.Orientation
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.core.model.layoutFor

/** The editor bound to its ViewModel. The only composable that sees the ViewModel. */
@Composable
fun EditorRoute(
    viewModel: EditorViewModel,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val currentOnClose by rememberUpdatedState(onClose)
    LaunchedEffect(state.closed) { if (state.closed) currentOnClose() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.onIntent(EditorIntent.Stopped) }
    RoomForKeyboard()
    EditorScreen(state, viewModel::onIntent, modifier)
}

/** Before Android 11 the window only tells how high the keyboard is when it is set to make room for it. */
@Composable
private fun RoomForKeyboard() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val before = window.attributes.softInputMode
        @Suppress("DEPRECATION") // Its replacement, the insets, is what this makes work.
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        onDispose { window.setSoftInputMode(before) }
    }
}

/**
 * Stateless: state in, intents out. The app bar, a line that says how the text is saved, Find when it is open, and the
 * text. Up from the first line and Ⓧ go to the buttons above, and Down from them to the text (design-system §13).
 */
@Composable
fun EditorScreen(
    state: EditorUiState,
    onIntent: (EditorIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(enabled = !state.closed) { onIntent(EditorIntent.Back) }
    val snackbars = remember { SnackbarHostState() }
    ShowMessage(state.message, snackbars, onIntent)
    val place = rememberEditorPlace()
    val ready = state.settings != null && (state.document != null || state.problem != null)
    if (ready) FocusText(state, place)
    OnGamepadAction { action ->
        val goesUp = action == GamepadAction.Menu && state.document != null
        if (goesUp) place.actions.requestFocus()
        goesUp
    }
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .onPreviewKeyEvent { onShortcut(it, place, onIntent) }
            .returnFocus(enabled = ready) { place.focusText(state) },
    ) {
        val wide = maxWidth >= HemisphereSizes.dualMinWidth
        val settings = state.settings ?: return@BoxWithConstraints
        val dual = layoutFor(settings.pinFor(currentOrientation()), wide) == PaneLayout.Dual
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = { TopBars(state, dual, place, onIntent) },
            snackbarHost = { HemisphereSnackbarHost(snackbars) },
            bottomBar = { Hints(place) },
        ) { padding ->
            val content = Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize()
            when {
                state.problem != null -> Problem(state.problem, content)
                state.document?.readOnly != null -> ReadOnlyText(state, state.document, place, content)
                state.document != null -> EditableText(state, state.document, place, onIntent, content)
            }
        }
    }
    QuestionDialog(state) { onIntent(EditorIntent.Answer(it)) }
}

@Composable
private fun TopBars(
    state: EditorUiState,
    dual: Boolean,
    place: EditorPlace,
    onIntent: (EditorIntent) -> Unit,
) {
    val sides = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
    Column {
        Column(Modifier.onDown { if (state.find == null) place.focusText(state) else place.findField.requestFocus() }) {
            EditorTopBar(state, dual, place, onIntent)
        }
        if (state.document != null) StatusLine(state, state.document, Modifier.windowInsetsPadding(sides))
        if (state.find != null) {
            FindBar(
                find = state.find,
                place = place,
                onIntent = {
                    onIntent(EditorIntent.Find(it))
                    if (it == FindIntent.Close) place.focusText(state)
                },
                modifier =
                    Modifier
                        .windowInsetsPadding(sides)
                        .onUp { place.actions.requestFocus() }
                        .onDown { place.focusText(state) },
            )
        }
    }
}

/** With a gamepad or a keyboard, focus starts in the text, or on Back when there is none. */
@Composable
private fun FocusText(
    state: EditorUiState,
    place: EditorPlace,
) {
    val showsFocus = LocalInputMode.current.showsFocus
    LaunchedEffect(Unit) {
        withFrameNanos {}
        if (showsFocus) place.focusText(state)
    }
}

/** The button hints. The on-screen keyboard has the room to itself. */
@Composable
private fun Hints(place: EditorPlace) {
    val keyboardShows = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    if (keyboardShows) return
    ButtonHintFooter(
        layout = LocalFaceButtonLayout.current,
        hints = if (place.isInText) ButtonHints.Text else ButtonHints.NoRows,
        dual = null,
        modifier =
            Modifier
                .background(HemisphereTheme.colors.surfaceRaised)
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                ),
    )
}

@Composable
private fun Problem(
    problem: OpenProblem,
    modifier: Modifier = Modifier,
) {
    Text(
        text = problem.text(),
        style = HemisphereTheme.typography.body,
        color = HemisphereTheme.colors.textPrimary,
        textAlign = TextAlign.Center,
        modifier = modifier.fillMaxWidth().padding(vertical = HemisphereSpacing.xxl, horizontal = HemisphereSpacing.xl),
    )
}

@Composable
private fun currentOrientation(): Orientation =
    if (LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE) {
        Orientation.Landscape
    } else {
        Orientation.Portrait
    }

/** Shows [message] in the snackbar, in place of the one showing, and tells the ViewModel when it is done. */
@Composable
private fun ShowMessage(
    message: EditorMessage?,
    snackbars: SnackbarHostState,
    onIntent: (EditorIntent) -> Unit,
) {
    val shown = message ?: return
    val text = shown.kind.text()
    val currentOnIntent by rememberUpdatedState(onIntent)
    val context = LocalContext.current
    LaunchedEffect(shown.id) {
        snackbars.showOnce(context, text) { currentOnIntent(EditorIntent.MessageShown(shown.id)) }
    }
}
