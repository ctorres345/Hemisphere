package io.github.ctorres345.hemisphere.feature.editor

import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.KeyEvent
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.viewinterop.AndroidView
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.designsystem.scrollsWithDpad
import io.github.ctorres345.hemisphere.core.input.GamepadAction
import io.github.ctorres345.hemisphere.core.input.OnGamepadAction
import kotlinx.coroutines.launch

/** The text to edit. The view shows what the state says, and each change it makes comes back as an intent. */
@Composable
internal fun EditableText(
    state: EditorUiState,
    document: EditorDocument,
    place: EditorPlace,
    onIntent: (EditorIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val current by rememberUpdatedState(state)
    val currentOnIntent by rememberUpdatedState(onIntent)
    val look = rememberTextLook()
    val hint = stringResource(R.string.editor_empty_hint)
    // The jump that was already made, so that turning the screen does not make it again.
    var jumped by rememberSaveable { mutableIntStateOf(0) }
    AndroidView(
        factory = { context ->
            EditorTextView(context).apply {
                // Not in update: a view lays out all of its text again each time it gets a hint, the same one too.
                this.hint = hint
                show(document.text)
                setSelection(place.cursorStart.coerceAtMost(text.length), place.cursorEnd.coerceAtMost(text.length))
                onEdit = { change ->
                    current.document?.let { currentOnIntent(EditorIntent.Edit(change, it.revision)) }
                }
                onCursor = { start, end ->
                    place.cursorStart = start
                    place.cursorEnd = end
                }
                onLeaveUp = { place.focusAboveText(current) }
                place.textView = this
            }
        },
        onRelease = { if (place.textView === it) place.textView = null },
        update = { view ->
            view.apply(look)
            view.show(document.text)
            val match = state.currentMatch
            view.mark(match, look.highlight)
            val jumps = state.find?.jumps ?: 0
            if (match != null && jumps != jumped) view.goTo(match)
            jumped = jumps
        },
        modifier = modifier.onFocusChanged { place.isInText = it.hasFocus }.ringWhile(place.isInText),
    )
    OnGamepadAction { action ->
        val key = PAGE_KEYS[action]
        if (key != null) place.textView?.page(key)
        key != null
    }
}

/** The focus ring, which `focusRing` does not draw here: Compose does not count a view inside it as focused itself. */
@Composable
private fun Modifier.ringWhile(focused: Boolean): Modifier =
    if (focused && LocalInputMode.current.showsFocus) {
        border(HemisphereSizes.focusRing, HemisphereTheme.colors.accent.focus, HemisphereShapes.row)
    } else {
        this
    }

private val PAGE_KEYS =
    mapOf(
        GamepadAction.PageUp to KeyEvent.KEYCODE_PAGE_UP,
        GamepadAction.PageDown to KeyEvent.KEYCODE_PAGE_DOWN,
    )

private fun EditorTextView.page(key: Int) {
    onKeyDown(key, KeyEvent(KeyEvent.ACTION_DOWN, key))
}

/** The theme's colors and sizes, as a view takes them. */
private data class TextLook(
    val color: Int,
    val hint: Int,
    val highlight: Int,
    val cursor: Int,
    val size: Float,
    val lineHeight: Float,
    val padding: Int,
    val cursorWidth: Int,
)

@Composable
private fun rememberTextLook(): TextLook {
    val colors = HemisphereTheme.colors
    val type = HemisphereTheme.typography.meta
    return with(LocalDensity.current) {
        TextLook(
            color = colors.textPrimary.toArgb(),
            hint = colors.textSecondary.toArgb(),
            highlight = colors.accent.tint.toArgb(),
            cursor = colors.accent.text.toArgb(),
            size = type.fontSize.toPx(),
            lineHeight = type.lineHeight.toPx(),
            padding = HemisphereSpacing.m.roundToPx(),
            cursorWidth = HemisphereSizes.focusRing.roundToPx(),
        )
    }
}

private fun EditorTextView.apply(look: TextLook) {
    if (tag == look) return
    tag = look
    setTextColor(look.color)
    setHintTextColor(look.hint)
    highlightColor = look.highlight
    setTextSize(TypedValue.COMPLEX_UNIT_PX, look.size)
    setLineSpacing(look.lineHeight - paint.getFontMetrics(null), 1f)
    setPadding(look.padding, look.padding, look.padding, look.padding)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        textCursorDrawable =
            GradientDrawable().apply {
                setColor(look.cursor)
                setSize(look.cursorWidth, 0)
            }
    }
}

/** A text that is only read, a few rows at a time, so that 10 MB opens as fast as a short one. */
@Composable
internal fun ReadOnlyText(
    state: EditorUiState,
    document: EditorDocument,
    place: EditorPlace,
    modifier: Modifier = Modifier,
) {
    val rows = document.rows ?: return
    val list = rememberLazyListState()
    val colors = HemisphereTheme.colors
    val style = HemisphereTheme.typography.meta.copy(fontFamily = FontFamily.Monospace, color = colors.textPrimary)
    val description = stringResource(R.string.editor_text)
    val match = state.currentMatch
    ShowMatch(state, list)
    PageWithStick(list)
    LazyColumn(
        state = list,
        contentPadding = PaddingValues(HemisphereSpacing.m),
        modifier =
            modifier
                .semantics { contentDescription = description }
                .focusRequester(place.reading)
                .focusRing()
                .scrollsWithDpad(list) { list.layoutInfo.viewportSize.height }
                .focusable(),
    ) {
        items(rows.count) { index ->
            val range = rows.range(index)
            val row =
                document.text
                    .substring(range)
                    .removeSuffix("\n")
                    .removeSuffix("\r")
            Text(
                text =
                    buildAnnotatedString {
                        append(row)
                        val start = maxOf((match?.first ?: 0) - range.first, 0)
                        val end = minOf((match?.last ?: -1) + 1 - range.first, row.length)
                        if (start < end) addStyle(SpanStyle(background = colors.accent.tint), start, end)
                    },
                style = style,
            )
        }
    }
}

/** Scrolls to the match when Find goes to one, unless its row already shows. */
@Composable
private fun ShowMatch(
    state: EditorUiState,
    list: LazyListState,
) {
    val jumps = state.find?.jumps ?: 0
    var jumped by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(jumps) {
        val row = state.currentMatch?.let { state.document?.rows?.rowAt(it.first) }
        val shows = list.layoutInfo.visibleItemsInfo.any { it.index == row }
        if (row != null && jumps != jumped && !shows) list.scrollToItem(row)
        jumped = jumps
    }
}

@Composable
private fun PageWithStick(list: LazyListState) {
    val scope = rememberCoroutineScope()
    OnGamepadAction { action ->
        val direction =
            when (action) {
                GamepadAction.PageUp -> -1
                GamepadAction.PageDown -> 1
                else -> 0
            }
        if (direction !=
            0
        ) {
            scope.launch {
                list.animateScrollBy(
                    direction *
                        list.layoutInfo.viewportSize.height
                            .toFloat(),
                )
            }
        }
        direction != 0
    }
}
