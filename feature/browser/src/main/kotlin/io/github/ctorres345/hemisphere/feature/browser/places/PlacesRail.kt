package io.github.ctorres345.hemisphere.feature.browser.places

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereRowHeight
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.domain.files.Place
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.feature.browser.R

/**
 * Places in Dual: a narrow rail of icons at the start of the screen (prototype `.rail`), with the
 * switch to Single and Settings at the bottom. It expands to show the names over the panes, which keep their
 * place, while a gamepad or keyboard has focus in it, or after a tap on it. A tap outside, Back or a choice
 * closes a tapped one.
 *
 * A gamepad that takes over while a tapped one is open gets the focus in it, not in the rows it covers; Back then
 * calls [RailActions.onLeave].
 */
@Composable
internal fun PlacesRail(
    ui: PlacesUi,
    places: List<Place>,
    current: VolumeId?,
    actions: RailActions,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val showsFocus = LocalInputMode.current.showsFocus
    val expanded by rememberUpdatedState(ui.railTapped || (focused && showsFocus))
    val inputModes = LocalInputModeManager.current
    val currentOnExpanded by rememberUpdatedState(actions.onExpanded)
    LaunchedEffect(expanded) { if (expanded) currentOnExpanded() }
    val width by animateDpAsState(if (expanded) HemisphereSizes.drawer else HemisphereSizes.rail, label = "rail")
    val title = stringResource(R.string.places_title)
    val colors = HemisphereTheme.colors
    val focus = remember { FocusRequester() }
    KeepFocusAsRowsChange(places.map { it.volume }, { focused }, focus)
    if (ui.railTapped) KeepFocusInside(focused, focus)
    BackHandler(enabled = ui.railTapped) {
        ui.railTapped = false
        if (showsFocus) actions.onLeave()
    }
    Box(modifier.fillMaxSize()) {
        if (ui.railTapped) DismissOnOutsideTap { ui.railTapped = false }
        Box(
            Modifier
                .width(width)
                .fillMaxHeight()
                .background(if (expanded) colors.surfaceOverlay else colors.surfaceCanvas)
                .pointerInput(Unit) { detectTapGestures { ui.railTapped = true } }
                .onTouchDown { if (expanded) ui.railTapped = true }
                .onFocusChanged {
                    val leftByTouch = inputModes.inputMode == InputMode.Touch
                    if (focused && !it.hasFocus && !leftByTouch) ui.railTapped = false
                    focused = it.hasFocus
                }.semantics {
                    paneTitle = title
                    isTraversalGroup = true
                }.focusRequester(focus)
                .focusGroup(),
        ) {
            RailRows(
                places = places,
                current = current,
                style =
                    PlaceRowStyle(
                        height = HemisphereRowHeight.default,
                        icon = HemisphereSizes.railIcon,
                        expanded = expanded,
                        onExpand = { ui.railTapped = true },
                    ),
                onChoice = {
                    ui.railTapped = false
                    actions.onChoice(it)
                },
            )
            VerticalDivider(Modifier.align(Alignment.CenterEnd), HemisphereSizes.border, colors.borderDefault)
        }
    }
}

/**
 * Asks for focus again when a change of [volumes] took away the row that had it. Android gives that focus to
 * something else on the screen, but only after the change is applied: hence the wait for a frame.
 */
@Composable
private fun KeepFocusAsRowsChange(
    volumes: List<Volume>,
    focused: () -> Boolean,
    focus: FocusRequester,
) {
    val currentFocused by rememberUpdatedState(focused)
    val focusedBefore = remember(volumes) { Snapshot.withoutReadObservation(focused) }
    LaunchedEffect(volumes) {
        if (!focusedBefore) return@LaunchedEffect
        withFrameNanos {}
        if (!currentFocused()) focus.requestFocus()
    }
}

/** Runs [action] before a row sees the touch, and leaves the touch to the row. */
private fun Modifier.onTouchDown(action: () -> Unit) =
    pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            action()
        }
    }

@Composable
private fun DismissOnOutsideTap(onDismiss: () -> Unit) {
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { currentOnDismiss() } })
}

@Composable
private fun RailRows(
    places: List<Place>,
    current: VolumeId?,
    style: PlaceRowStyle,
    onChoice: (PlaceChoice) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = HemisphereSpacing.xs, vertical = HemisphereSpacing.s),
        verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.xs),
    ) {
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.xs),
        ) {
            VolumeRows(places, current, style, onChoice)
            TrashRow(style, onChoice)
        }
        SingleLayoutRow(style, onChoice)
        SettingsRow(style, onChoice)
    }
}
