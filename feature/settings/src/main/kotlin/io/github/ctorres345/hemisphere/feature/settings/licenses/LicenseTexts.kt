package io.github.ctorres345.hemisphere.feature.settings.licenses

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.model.License
import io.github.ctorres345.hemisphere.feature.settings.SectionHeader
import kotlinx.coroutines.launch

/** How much of the screen one D-pad press scrolls, so some lines stay in view to read on from. */
private const val PAGE_FRACTION = 0.6f

/** The full text of each license. Nothing in it can be pressed, so the D-pad scrolls it as one block. */
@Composable
internal fun LicenseTexts(
    licenses: List<License>,
    modifier: Modifier = Modifier,
    focus: FocusRequester = remember { FocusRequester() },
) {
    FocusOnStart(focus)
    val state = rememberLazyListState()
    val texts = remember(licenses) { licenses.map { it.name to licenseParagraphs(it.text) } }
    LazyColumn(
        modifier =
            modifier
                .focusRequester(focus)
                .focusRing()
                .scrollsWithDpad(state)
                .focusable(),
        state = state,
        contentPadding = PaddingValues(bottom = HemisphereSpacing.l),
    ) {
        texts.forEach { (name, paragraphs) ->
            item { SectionHeader(name) }
            items(paragraphs) { paragraph ->
                Text(
                    text = paragraph,
                    style = HemisphereTheme.typography.meta,
                    color = HemisphereTheme.colors.textPrimary,
                    modifier = Modifier.padding(horizontal = HemisphereSpacing.l, vertical = HemisphereSpacing.xs),
                )
            }
        }
    }
}

/** Up and Down scroll until the text ends; past the end the press moves focus, as to Back in the app bar. */
@Composable
private fun Modifier.scrollsWithDpad(state: LazyListState): Modifier {
    val scope = rememberCoroutineScope()
    return onKeyEvent { event ->
        val direction =
            when (event.key) {
                Key.DirectionDown -> if (state.canScrollForward) 1 else 0
                Key.DirectionUp -> if (state.canScrollBackward) -1 else 0
                else -> 0
            }
        if (direction != 0 && event.type == KeyEventType.KeyDown) {
            scope.launch { state.animateScrollBy(direction * PAGE_FRACTION * state.layoutInfo.viewportSize.height) }
        }
        direction != 0
    }
}
