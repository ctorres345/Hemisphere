package io.github.ctorres345.hemisphere.feature.browser.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import io.github.ctorres345.hemisphere.core.designsystem.Chip
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.feature.browser.R
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent

/**
 * The line between the search field and the results: how far [search] is, and the chip that widens it. D-pad up from
 * the chip goes to the text [field] if it shows: by position it would stop at the button that clears it.
 */
@Composable
internal fun SearchStatus(
    search: SearchState,
    field: FocusRequester?,
    onIntent: (PaneIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = HemisphereSpacing.l, vertical = HemisphereSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.s),
    ) {
        Text(
            text = search.statusText(),
            style = HemisphereTheme.typography.meta,
            color = HemisphereTheme.colors.textSecondary,
            modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
        )
        val upToField = if (field == null) Modifier else Modifier.focusProperties { up = field }
        Chip(
            text = stringResource(R.string.search_all_storage),
            selected = search.everywhere,
            press = {
                toggleable(value = search.everywhere, role = Role.Checkbox) {
                    onIntent(PaneIntent.Search(SearchIntent.Widen(it)))
                }
            },
            modifier = upToField,
        )
    }
}

@Composable
private fun SearchState.statusText(): String =
    when {
        query.isBlank -> ""
        running -> stringResource(R.string.search_running)
        limited -> stringResource(R.string.search_limited, results.size)
        else -> pluralStringResource(R.plurals.search_found, results.size, results.size)
    }
