package io.github.ctorres345.hemisphere.feature.browser

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalSteppedDown

/**
 * Brings the row [key], at [index] in the list, on screen, and on a gamepad or a keyboard focuses it. In a
 * pane the user has left, it gets no focus: that would make the pane active again. Then [onShown], so it
 * happens once.
 */
@Composable
internal fun RevealRow(
    key: String,
    index: Int,
    listState: LazyListState,
    focus: FocusRequester,
    onShown: () -> Unit,
) {
    val takesFocus = LocalInputMode.current.showsFocus && !LocalSteppedDown.current
    val currentOnShown by rememberUpdatedState(onShown)
    LaunchedEffect(key, index) {
        awaitRowsLaidOut()
        if (!listState.showsWhole(key)) listState.scrollToItem(index)
        if (takesFocus) focus.requestFocus()
        currentOnShown()
    }
}

private suspend fun awaitRowsLaidOut() = withFrameNanos {}

private fun LazyListState.showsWhole(key: String): Boolean {
    val row = layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return false
    return row.offset >= layoutInfo.viewportStartOffset && row.offset + row.size <= layoutInfo.viewportEndOffset
}
