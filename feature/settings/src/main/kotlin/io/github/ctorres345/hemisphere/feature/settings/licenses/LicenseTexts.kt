package io.github.ctorres345.hemisphere.feature.settings.licenses

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.SectionHeader
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.designsystem.scrollsWithDpad
import io.github.ctorres345.hemisphere.core.model.License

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
                .scrollsWithDpad(state) { state.layoutInfo.viewportSize.height }
                .focusable(),
        state = state,
        contentPadding = PaddingValues(bottom = HemisphereSpacing.l),
    ) {
        texts.forEachIndexed { index, (name, paragraphs) ->
            item { SectionHeader(name, first = index == 0) }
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
