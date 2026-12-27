package io.github.ctorres345.hemisphere.feature.browser

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import io.github.ctorres345.hemisphere.core.designsystem.Accent
import io.github.ctorres345.hemisphere.core.designsystem.GrayButton
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.search.SearchState
import io.github.ctorres345.hemisphere.feature.browser.selection.offersNewFolder

/** In place of the results: what to do while nothing is typed, else that there are none. */
@Composable
internal fun NothingFound(
    search: SearchState,
    modifier: Modifier = Modifier,
) {
    val blank = search.query.isBlank
    val body = if (blank) R.string.search_hint_folder else R.string.search_nothing_widen
    // The keyboard comes and goes under it, so it stays at the top.
    WithoutRows(modifier, Alignment.Top) {
        WhyNoRows(
            text = stringResource(if (blank) R.string.search_hint else R.string.search_nothing),
            body = if (search.everywhere) null else stringResource(body),
        )
    }
}

/** The sun of the app's icon as it sets, and a New folder [button], unless nothing can be put in [tab]'s folder. */
@Composable
internal fun EmptyFolder(
    tab: TabState,
    onIntent: (PaneIntent) -> Unit,
    button: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val takesFiles = tab.offersNewFolder
    WithoutRows(modifier) {
        SettingSun(Modifier.padding(bottom = HemisphereSpacing.s))
        WhyNoRows(
            text = stringResource(R.string.browser_empty_folder),
            body = if (takesFiles) stringResource(R.string.browser_empty_folder_hint) else null,
        )
        if (takesFiles) {
            val newFolder = stringResource(R.string.new_folder)
            GrayButton(
                text = newFolder,
                onClick = {
                    onIntent(PaneIntent.NewEntry(Entry.Kind.Folder, from = tab.folder, suggestion = newFolder))
                },
                modifier = Modifier.padding(top = HemisphereSpacing.s).focusRequester(button),
                icon = R.drawable.ic_new_folder,
            )
        }
    }
}

@Composable
private fun SettingSun(modifier: Modifier = Modifier) {
    Box(modifier) {
        Icon(
            painter = painterResource(R.drawable.ic_empty_sun),
            contentDescription = null,
            tint =
                HemisphereTheme.colors.accents
                    .getValue(Accent.Orange)
                    .fill,
        )
        Icon(
            painter = painterResource(R.drawable.ic_empty_horizon),
            contentDescription = null,
            tint = HemisphereTheme.colors.borderStrong,
        )
    }
}

/** What a pane shows in place of its rows, one below the other. */
@Composable
internal fun WithoutRows(
    modifier: Modifier = Modifier,
    alignment: Alignment.Vertical = Alignment.CenterVertically,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(vertical = HemisphereSpacing.xxl, horizontal = HemisphereSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.s, alignment),
        content = content,
    )
}

/** Why there are no rows, for [WithoutRows], and in [body] what to do about it. */
@Composable
internal fun ColumnScope.WhyNoRows(
    text: String,
    body: String? = null,
) {
    Text(
        text = text,
        style = HemisphereTheme.typography.heading,
        color = HemisphereTheme.colors.textPrimary,
        textAlign = TextAlign.Center,
    )
    if (body != null) {
        Text(
            text = body,
            style = HemisphereTheme.typography.body,
            color = HemisphereTheme.colors.textSecondary,
            textAlign = TextAlign.Center,
        )
    }
}
