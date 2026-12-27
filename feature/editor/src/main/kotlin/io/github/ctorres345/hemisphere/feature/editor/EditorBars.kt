package io.github.ctorres345.hemisphere.feature.editor

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.focusRing

/** Back, the file's name, and the buttons for its text. The lower bar is [dual]'s, as on the other screens. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditorTopBar(
    state: EditorUiState,
    dual: Boolean,
    place: EditorPlace,
    onIntent: (EditorIntent) -> Unit,
) {
    TopAppBar(
        title = {
            Text(
                text = state.name,
                style = HemisphereTheme.typography.heading,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
            )
        },
        navigationIcon = {
            BarButton(R.drawable.ic_back, R.string.editor_back, {
                onIntent(EditorIntent.Back)
            }, Modifier.focusRequester(place.back))
        },
        actions = { state.document?.let { TextActions(state, it, place, onIntent) } },
        expandedHeight = if (dual) HemisphereSizes.topBar else HemisphereSizes.appBar,
        windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
    )
}

@Composable
private fun RowScope.TextActions(
    state: EditorUiState,
    document: EditorDocument,
    place: EditorPlace,
    onIntent: (EditorIntent) -> Unit,
) {
    val canEdit = document.readOnly == null
    BarButton(
        icon = R.drawable.ic_search,
        label = R.string.editor_find,
        onClick = { onIntent(EditorIntent.Find(FindIntent.Open(place.cursorStart))) },
        modifier = if (canEdit) Modifier else Modifier.focusRequester(place.actions),
    )
    if (canEdit) {
        BarButton(
            icon = R.drawable.ic_undo,
            label = R.string.editor_undo,
            onClick = { onIntent(EditorIntent.Undo) },
            enabled = document.undo.isNotEmpty(),
        )
        BarButton(
            icon = R.drawable.ic_redo,
            label = R.string.editor_redo,
            onClick = { onIntent(EditorIntent.Redo) },
            enabled = document.redo.isNotEmpty(),
        )
    }
    BarButton(
        icon = R.drawable.ic_save_file,
        label = R.string.editor_save,
        onClick = { onIntent(EditorIntent.Save) },
        enabled = state.canSave,
        modifier = if (canEdit) Modifier.focusRequester(place.actions) else Modifier,
    )
}

/**
 * A button that is not [enabled] looks and reads so and does nothing, but it keeps a gamepad's focus: Undo is off
 * after its last press, and the focus must not jump into the text then.
 */
@Composable
internal fun BarButton(
    @DrawableRes icon: Int,
    @StringRes label: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = HemisphereTheme.colors
    IconButton(
        onClick = { if (enabled) onClick() },
        modifier =
            modifier
                .focusRing()
                .sizeIn(maxHeight = HemisphereSizes.topBar)
                .semantics { if (!enabled) disabled() },
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = stringResource(label),
            tint = if (enabled) colors.textSecondary else colors.textTertiary,
        )
    }
}

/** The encoding and the line endings, and at the end whether the text is saved or why it cannot be changed. */
@Composable
internal fun StatusLine(
    state: EditorUiState,
    document: EditorDocument,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    .padding(horizontal = HemisphereSpacing.l, vertical = HemisphereSpacing.xs)
                    .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.l),
        ) {
            StatusText(encodingName(document.format))
            StatusText(stringResource(document.format.lineEnding.label))
            StatusText(saveStatus(state, document).orEmpty(), Modifier.weight(1f), TextAlign.End)
        }
        HorizontalDivider(thickness = HemisphereSizes.border, color = HemisphereTheme.colors.borderDefault)
    }
}

@Composable
private fun StatusText(
    text: String,
    modifier: Modifier = Modifier,
    textAlign: TextAlign = TextAlign.Start,
) {
    Text(
        text = text,
        style = HemisphereTheme.typography.meta,
        color = HemisphereTheme.colors.textSecondary,
        textAlign = textAlign,
        modifier = modifier,
    )
}
