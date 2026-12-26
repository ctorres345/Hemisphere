package io.github.ctorres345.hemisphere.feature.browser.details

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.OutlineButton
import io.github.ctorres345.hemisphere.core.designsystem.SheetWindow
import io.github.ctorres345.hemisphere.core.domain.details.ChecksumProgress
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.R

/** Shows the details sheet while it is open. */
@Composable
internal fun DetailsSheetHost(
    state: BrowserUiState,
    onIntent: (BrowserIntent) -> Unit,
) {
    val details = state.details ?: return
    val onDetailsIntent: (DetailsIntent) -> Unit = remember(onIntent) { { onIntent(BrowserIntent.ShowDetails(it)) } }
    key(details.items) {
        SheetWindow(onClose = { onDetailsIntent(DetailsIntent.Close) }) {
            DetailsSheetContent(details, state.volumes, onDetailsIntent, it)
        }
    }
}

/**
 * What the sheet holds: the facts, a file's checksums, then Close, which stays in view. With a gamepad or a keyboard
 * focus starts on the facts, where the D-pad scrolls. When the focused button goes away, as Stop does once a file is
 * read, focus moves to the first checksum, or back to the facts.
 */
@Composable
internal fun DetailsSheetContent(
    details: Details,
    volumes: List<Volume>,
    onIntent: (DetailsIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val several = pluralStringResource(R.plurals.details_title, details.items.size, details.items.size)
    val title = if (details.items.size == 1) stringResource(R.string.action_details) else several
    val scroll = rememberScrollState()
    val facts = remember { FocusRequester() }
    val firstChecksum = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    var isOnStop by remember { mutableStateOf(false) }
    val showsFocus = LocalInputMode.current.showsFocus
    val read = details.checksums is ChecksumProgress.Done
    // Looked up before Stop goes: Compose then hands its focus to some neighbor.
    val lostStop = remember(read) { read && isOnStop }
    LaunchedEffect(read) {
        if (showsFocus && lostStop) {
            withFrameNanos {}
            firstChecksum.requestFocus()
        }
    }
    LaunchedEffect(showsFocus, hasFocus) {
        if (showsFocus && !hasFocus) {
            withFrameNanos {}
            (if (read) firstChecksum else facts).requestFocus()
        }
    }
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .imePadding()
                .semantics { paneTitle = title }
                .onFocusChanged { hasFocus = it.hasFocus }
                .focusGroup()
                .padding(start = HemisphereSpacing.m, end = HemisphereSpacing.m, bottom = HemisphereSpacing.l),
        verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.m),
    ) {
        Text(
            text = title,
            style = HemisphereTheme.typography.title,
            color = HemisphereTheme.colors.textPrimary,
            modifier = Modifier.padding(horizontal = RING_CLEARANCE).semantics { heading() },
        )
        Column(
            modifier = Modifier.weight(1f, fill = false).verticalScroll(scroll).padding(RING_CLEARANCE),
            verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.l),
        ) {
            FactRows(factsOf(details, volumes), scroll, Modifier.focusRequester(facts))
            if (details.file != null) {
                ChecksumSection(details, onIntent, firstChecksum, onStopFocus = { isOnStop = it })
            }
        }
        OutlineButton(
            text = stringResource(R.string.details_close),
            onClick = { onIntent(DetailsIntent.Close) },
            modifier = Modifier.align(Alignment.End).padding(horizontal = RING_CLEARANCE),
        )
    }
}

/** What the focus ring around a block needs beside it, where the list would cut it off. */
private val RING_CLEARANCE = HemisphereSpacing.xs
