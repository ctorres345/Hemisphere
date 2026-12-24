package io.github.ctorres345.hemisphere.feature.browser

import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListLayoutInfo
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
        listState.showRow(key, index)
        if (takesFocus) focus.requestFocus()
        currentOnShown()
    }
}

/** Scrolls to the row [key], at [index] in the list, unless all of it is in view. */
internal suspend fun LazyListState.showRow(
    key: String,
    index: Int,
) {
    if (!showsWhole(key)) scrollToItem(index)
}

internal suspend fun awaitRowsLaidOut() = withFrameNanos {}

private fun LazyListState.showsWhole(key: String): Boolean =
    layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }?.let(layoutInfo::showsWhole) == true

/** Whether all of [item] is in view. */
internal fun LazyListLayoutInfo.showsWhole(item: LazyListItemInfo): Boolean =
    item.offset >= viewportStartOffset && item.offset + item.size <= viewportEndOffset
