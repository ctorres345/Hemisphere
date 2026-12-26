package io.github.ctorres345.hemisphere.feature.browser.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.designsystem.leavesWithUpAndDown
import io.github.ctorres345.hemisphere.feature.browser.R
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent

/** The text is kept here and reported to the ViewModel: the keyboard needs each change back at once. */
@Composable
internal fun SearchField(
    state: SearchFieldState,
    onIntent: (PaneIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val search = state.tab.search ?: return
    var value by remember(state.pane, state.tab.id, state.tab.folder) {
        mutableStateOf(TextFieldValue(search.text, TextRange(search.text.length)))
    }
    val focus = state.pane.searchField
    LaunchedEffect(Unit) {
        if (state.active && search.text.isEmpty() && !state.pane.tabs.isInRow) {
            withFrameNanos {}
            focus.requestFocus()
        }
    }
    val onChange: (TextFieldValue) -> Unit = {
        val changed = it.text != value.text
        value = it
        if (changed) {
            state.pane.focusWhenListed = false
            onIntent(PaneIntent.Search(SearchIntent.Type(it.text)))
        }
    }
    val colors = HemisphereTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = HemisphereSizes.button)
            .background(colors.surfaceRaised, HemisphereShapes.row)
            .border(HemisphereSizes.border, colors.borderStrong, HemisphereShapes.row),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FieldInput(state, value, onChange, Modifier.weight(1f))
        if (value.text.isNotEmpty()) {
            ClearButton {
                onChange(TextFieldValue())
                focus.requestFocus()
            }
        }
    }
}

@Composable
private fun FieldInput(
    state: SearchFieldState,
    value: TextFieldValue,
    onChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = HemisphereTheme.colors
    val keyboard = LocalSoftwareKeyboardController.current
    val label = state.label
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = HemisphereTheme.typography.body.copy(color = colors.textPrimary),
        cursorBrush = SolidColor(colors.accent.text),
        keyboardOptions = SEARCH_KEYBOARD,
        keyboardActions =
            KeyboardActions(
                onSearch = {
                    keyboard?.hide()
                    state.pane.focusWhenListed = true
                },
            ),
        decorationBox = { field -> FieldText(field, hint = label.takeIf { value.text.isEmpty() }) },
        modifier =
            modifier
                .focusRequester(state.pane.searchField)
                .leavesWithUpAndDown()
                .leavesAtItsEnds(value)
                .focusRing()
                .semantics { contentDescription = label },
    )
}

@Composable
private fun FieldText(
    field: @Composable () -> Unit,
    hint: String?,
) {
    Box(
        Modifier.heightIn(min = HemisphereSizes.button).padding(horizontal = HemisphereSpacing.m),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (hint != null) {
            Text(
                text = hint,
                style = HemisphereTheme.typography.body,
                color = HemisphereTheme.colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        field()
    }
}

@Composable
private fun ClearButton(onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(HemisphereSizes.button).focusRing()) {
        Icon(
            painter = painterResource(R.drawable.ic_close),
            contentDescription = stringResource(R.string.search_clear),
            tint = HemisphereTheme.colors.textSecondary,
            modifier = Modifier.size(HemisphereSizes.buttonIcon),
        )
    }
}

/** Right at the end of [value] goes to the button that clears it, and Left at its start to the one that closes. */
@Composable
private fun Modifier.leavesAtItsEnds(value: TextFieldValue): Modifier {
    val focusManager = LocalFocusManager.current
    val endsAtRight = LocalLayoutDirection.current == LayoutDirection.Ltr
    return onPreviewKeyEvent { event ->
        val direction =
            when (event.key) {
                Key.DirectionRight -> FocusDirection.Right
                Key.DirectionLeft -> FocusDirection.Left
                else -> null
            }
        val toEnd = endsAtRight == (direction == FocusDirection.Right)
        val isThere = value.selection == TextRange(if (toEnd) value.text.length else 0)
        val hasButton = !toEnd || value.text.isNotEmpty()
        direction != null && event.type == KeyEventType.KeyDown && isThere && hasButton &&
            focusManager.moveFocus(direction)
    }
}

/** What is typed is searched as it is, so no word is swapped for the keyboard's own guess. */
private val SEARCH_KEYBOARD =
    KeyboardOptions(
        capitalization = KeyboardCapitalization.None,
        autoCorrectEnabled = false,
        imeAction = ImeAction.Search,
    )
