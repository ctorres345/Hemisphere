package io.github.ctorres345.hemisphere.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.LayoutDirection
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.focusRing

/** The words to look for, which match is shown of how many, and the buttons to go through them. */
@Composable
internal fun FindBar(
    find: FindState,
    place: EditorPlace,
    onIntent: (FindIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasMatches = find.matches.starts.isNotEmpty()
    Row(
        modifier.fillMaxWidth().padding(horizontal = HemisphereSpacing.s, vertical = HemisphereSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FindField(find, place, onIntent, Modifier.weight(1f))
        BarButton(
            icon = R.drawable.ic_previous,
            label = R.string.editor_find_previous,
            onClick = { onIntent(FindIntent.Previous) },
            enabled = hasMatches,
        )
        BarButton(R.drawable.ic_next, R.string.editor_find_next, { onIntent(FindIntent.Next) }, enabled = hasMatches)
        BarButton(R.drawable.ic_close, R.string.editor_find_close, { onIntent(FindIntent.Close) })
    }
}

@Composable
private fun FindField(
    find: FindState,
    place: EditorPlace,
    onIntent: (FindIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = HemisphereTheme.colors
    // Kept here too, as the keyboard needs each change back at once.
    var value by remember { mutableStateOf(TextFieldValue(find.query, TextRange(find.query.length))) }
    LaunchedEffect(Unit) {
        withFrameNanos {}
        if (find.query.isEmpty()) place.findField.requestFocus()
    }
    val label = stringResource(R.string.editor_find_hint)
    Row(
        modifier
            .heightIn(min = HemisphereSizes.button)
            .background(colors.surfaceRaised, HemisphereShapes.row)
            .border(HemisphereSizes.border, colors.borderStrong, HemisphereShapes.row),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            value = value,
            onValueChange = {
                val changed = it.text != value.text
                value = it
                if (changed) onIntent(FindIntent.Type(it.text))
            },
            singleLine = true,
            textStyle = HemisphereTheme.typography.body.copy(color = colors.textPrimary),
            cursorBrush = SolidColor(colors.accent.text),
            keyboardOptions = FIND_KEYBOARD,
            keyboardActions = KeyboardActions(onSearch = { onIntent(FindIntent.Next) }),
            decorationBox = { field ->
                Box(
                    Modifier.heightIn(min = HemisphereSizes.button).padding(horizontal = HemisphereSpacing.m),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.text.isEmpty()) {
                        Text(label, style = HemisphereTheme.typography.body, color = colors.textSecondary, maxLines = 1)
                    }
                    field()
                }
            },
            modifier =
                Modifier
                    .weight(1f)
                    .focusRequester(place.findField)
                    .leavesToTheButtons(value)
                    .focusRing()
                    .semantics { contentDescription = label },
        )
        if (find.searched && find.query.isNotEmpty()) FindCount(find)
    }
}

@Composable
private fun FindCount(
    find: FindState,
    modifier: Modifier = Modifier,
) {
    Text(
        text = find.countText(),
        style = HemisphereTheme.typography.meta,
        color = HemisphereTheme.colors.textSecondary,
        maxLines = 1,
        modifier = modifier.padding(end = HemisphereSpacing.m).semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
private fun FindState.countText(): String {
    val count = matches.starts.size
    return when {
        count == 0 -> stringResource(R.string.editor_find_none)
        matches.more -> stringResource(R.string.editor_find_count_more, current + 1, count)
        else -> stringResource(R.string.editor_find_count, current + 1, count)
    }
}

/** The arrow toward the buttons goes to them once the cursor is at the end of [value]. */
@Composable
private fun Modifier.leavesToTheButtons(value: TextFieldValue): Modifier {
    val focusManager = LocalFocusManager.current
    val toEnd = if (LocalLayoutDirection.current == LayoutDirection.Ltr) Key.DirectionRight else Key.DirectionLeft
    return onPreviewKeyEvent { event ->
        event.key == toEnd && event.type == KeyEventType.KeyDown && value.selection == TextRange(value.text.length) &&
            focusManager.moveFocus(FocusDirection.Next)
    }
}

/** What is typed is looked for as it is, so no word is swapped for the keyboard's own guess. */
private val FIND_KEYBOARD =
    KeyboardOptions(
        capitalization = KeyboardCapitalization.None,
        autoCorrectEnabled = false,
        imeAction = ImeAction.Search,
    )
