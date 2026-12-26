package io.github.ctorres345.hemisphere.feature.browser

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.feature.browser.search.SearchState

/** In place of the results: what to do while nothing is typed, else that there are none. */
@Composable
internal fun NothingFound(
    search: SearchState,
    modifier: Modifier = Modifier,
) {
    val blank = search.query.isBlank
    val body = if (blank) R.string.search_hint_folder else R.string.search_nothing_widen
    CenteredText(
        text = stringResource(if (blank) R.string.search_hint else R.string.search_nothing),
        modifier = modifier,
        body = if (search.everywhere) null else stringResource(body),
    )
}

/** The prototype's .empty: a centred block at the top of the list, with an optional [icon] above and [body] below. */
@Composable
internal fun CenteredText(
    text: String,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    body: String? = null,
) {
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(vertical = HemisphereSpacing.xxl, horizontal = HemisphereSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.s),
    ) {
        if (icon != null) {
            Icon(painterResource(icon), contentDescription = null, tint = HemisphereTheme.colors.textSecondary)
        }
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
}
