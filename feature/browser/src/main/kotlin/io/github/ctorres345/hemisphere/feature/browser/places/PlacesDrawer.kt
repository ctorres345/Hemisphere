package io.github.ctorres345.hemisphere.feature.browser.places

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.feature.browser.R

/**
 * Places in Single: a modal drawer over the whole screen (prototype `.drawer`), shown while it is open in [ui].
 * Back or a tap outside closes it. While it is open the D-pad stays in it: the open flag is read as focus
 * tries to leave, so closing it first lets focus go.
 */
@Composable
internal fun PlacesDrawer(
    ui: PlacesUi,
    shown: PlacesShown,
    onChoice: (PlaceChoice) -> Unit,
) {
    val onDismiss = ui::closeDrawer
    val label = stringResource(R.string.places_close)
    BackHandler(enabled = ui.drawerOpen, onBack = onDismiss)
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(ui.drawerOpen, enter = fadeIn(), exit = fadeOut()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.scrim)
                    .pointerInput(onDismiss) { detectTapGestures { onDismiss() } }
                    .semantics {
                        contentDescription = label
                        onClick {
                            onDismiss()
                            true
                        }
                    },
            )
        }
        val towardStartEdge = if (LocalLayoutDirection.current == LayoutDirection.Ltr) -1 else 1
        AnimatedVisibility(
            ui.drawerOpen,
            enter = slideInHorizontally { it * towardStartEdge },
            exit = slideOutHorizontally { it * towardStartEdge },
        ) {
            DrawerSheet(ui, shown, onChoice)
        }
    }
}

@Composable
private fun DrawerSheet(
    ui: PlacesUi,
    shown: PlacesShown,
    onChoice: (PlaceChoice) -> Unit,
) {
    val title = stringResource(R.string.places_title)
    val mode = LocalInputMode.current
    val focus = remember { FocusRequester() }
    val focusInside = remember { mutableStateOf(false) }
    if (ui.drawerOpen) KeepFocusInside(focusInside.value, focus)
    val style = PlaceRowStyle(height = mode.rowHeight, icon = HemisphereSizes.placeIcon)
    Column(
        modifier =
            Modifier
                .width(HemisphereSizes.drawer)
                .fillMaxHeight()
                .background(HemisphereTheme.colors.surfaceOverlay)
                .consumeTaps()
                .semantics {
                    paneTitle = title
                    isTraversalGroup = true
                }.onFocusChanged { focusInside.value = it.hasFocus }
                .focusRequester(focus)
                .focusProperties { onExit = { if (ui.drawerOpen) cancelFocusChange() } }
                .focusGroup()
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical),
                ).padding(vertical = HemisphereSpacing.l, horizontal = HemisphereSpacing.s),
        verticalArrangement = Arrangement.spacedBy(HemisphereSizes.placeGap),
    ) {
        SectionLabel(stringResource(R.string.places_storage))
        VolumeRows(shown, style, onChoice)
        if (shown.bookmarks.isNotEmpty()) {
            SectionLabel(stringResource(R.string.places_bookmarks))
            BookmarkRows(shown, style, onChoice)
        }
        if (shown.common.isNotEmpty()) {
            SectionLabel(stringResource(R.string.places_folders))
            CommonFolderRows(shown, style, onChoice)
        }
        SectionLabel(title)
        TrashRow(style, onChoice)
        FtpRow(style, onChoice)
        SettingsRow(style, onChoice)
    }
}

/** Asks for focus when it is not [inside] on a gamepad or keyboard, as after its row left the list. */
@Composable
internal fun KeepFocusInside(
    inside: Boolean,
    focus: FocusRequester,
) {
    val showsFocus = LocalInputMode.current.showsFocus
    LaunchedEffect(showsFocus, inside) { if (showsFocus && !inside) focus.requestFocus() }
}

private fun Modifier.consumeTaps() = pointerInput(Unit) { detectTapGestures {} }

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = HemisphereTheme.typography.caption,
        color = HemisphereTheme.colors.textSecondary,
        modifier =
            Modifier
                .padding(horizontal = HemisphereSpacing.m)
                .padding(top = HemisphereSpacing.m, bottom = HemisphereSpacing.xs)
                .semantics { heading() },
    )
}
