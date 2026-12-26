package io.github.ctorres345.hemisphere.feature.ftp

import androidx.annotation.StringRes
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import io.github.ctorres345.hemisphere.core.designsystem.FilledButton
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.OutlineButton
import io.github.ctorres345.hemisphere.core.designsystem.returnFocus
import io.github.ctorres345.hemisphere.core.domain.ftp.FtpSharing
import io.github.ctorres345.hemisphere.core.model.FtpOffReason
import io.github.ctorres345.hemisphere.core.model.FtpServerState
import kotlinx.coroutines.launch
import io.github.ctorres345.hemisphere.core.designsystem.R as DesignSystemR

@Suppress("LongParameterList") // The screen's one list: its state, its ways out, and how it is laid out.
@Composable
internal fun FtpSections(
    state: FtpUiState,
    sharing: FtpSharing,
    onIntent: (FtpIntent) -> Unit,
    exits: FtpExits,
    start: StartFocus?,
    onPlaced: () -> Unit,
    wide: Boolean,
    modifier: Modifier = Modifier,
) {
    val scroll = rememberScrollState()
    val button = remember { FocusRequester() }
    val folder = remember { FocusRequester() }
    val buttonWorks = !sharing.isOff || state.canStart
    // While it is on, the folder's row cannot be pressed, but then Stop can.
    val giveFocus = { if (buttonWorks) button.requestFocus() else folder.requestFocus() }
    PlaceFocus(ready = start != null && sharing.hasNetwork != null, onPlaced) {
        if (start == StartFocus.Folder && sharing.isOff) folder.requestFocus() else giveFocus()
    }
    Column(
        // The button that goes off takes the focus with it, as when the Wi-Fi goes.
        modifier
            .returnFocus { giveFocus() }
            .verticalScroll(scroll)
            .sideMargin(wide)
            .padding(bottom = HemisphereSpacing.l),
    ) {
        Box(Modifier.showsTopOnFocus(scroll)) {
            StartOrStop(sharing, buttonWorks, onIntent, exits, button)
        }
        val on = sharing.server as? FtpServerState.On
        if (on != null) {
            ConnectSection(on, state.password, onIntent)
        }
        SharingSection(sharing, onIntent, folder)
        StepsSection()
    }
}

@Composable
private fun PlaceFocus(
    ready: Boolean,
    onPlaced: () -> Unit,
    place: () -> Unit,
) {
    val showsFocus = LocalInputMode.current.showsFocus
    val currentPlace by rememberUpdatedState(place)
    val currentOnPlaced by rememberUpdatedState(onPlaced)
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        withFrameNanos {}
        if (showsFocus) currentPlace()
        currentOnPlaced()
    }
}

/** What is above the button cannot take focus, so a gamepad could not scroll back to it. */
@Composable
private fun Modifier.showsTopOnFocus(scroll: ScrollState): Modifier {
    val scope = rememberCoroutineScope()
    return onFocusChanged { if (it.hasFocus) scope.launch { scroll.animateScrollTo(0) } }
}

/** Whether the folder is shared, why not, what FTP does not protect, and the button. */
@Composable
private fun StartOrStop(
    sharing: FtpSharing,
    enabled: Boolean,
    onIntent: (FtpIntent) -> Unit,
    exits: FtpExits,
    button: FocusRequester,
) {
    val isOff = sharing.isOff
    Column(
        Modifier.fillMaxWidth().padding(HemisphereSpacing.l),
        verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.m),
    ) {
        Column(
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.xs),
        ) {
            Text(
                text = stringResource(sharing.server.title()),
                style = HemisphereTheme.typography.title,
                color = HemisphereTheme.colors.textPrimary,
            )
            sharing.problems().forEach { Notice(stringResource(it), isProblem = true) }
        }
        Notice(stringResource(R.string.ftp_warning), isProblem = false)
        Row(horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.s)) {
            FilledButton(
                text = stringResource(if (isOff) R.string.ftp_start else R.string.ftp_stop),
                onClick = { if (isOff) exits.onStart() else onIntent(FtpIntent.Stop) },
                modifier = Modifier.focusRequester(button),
                enabled = enabled,
            )
            if (sharing.server == FtpServerState.Off(FtpOffReason.NoLocalNetworkAccess)) {
                OutlineButton(stringResource(R.string.ftp_open_app_settings), exits.onOpenAppSettings)
            }
        }
    }
}

/** A line with an icon before it: the color never says it alone. */
@Composable
private fun Notice(
    text: String,
    isProblem: Boolean,
) {
    val color = if (isProblem) HemisphereTheme.colors.danger else HemisphereTheme.colors.warning
    Row(horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.s)) {
        Icon(painterResource(DesignSystemR.drawable.ic_info), contentDescription = null, tint = color)
        Text(text, style = HemisphereTheme.typography.meta, color = HemisphereTheme.colors.textSecondary)
    }
}

@StringRes
private fun FtpServerState.title(): Int =
    when (this) {
        is FtpServerState.Off -> R.string.ftp_off
        FtpServerState.Starting -> R.string.ftp_starting
        is FtpServerState.On -> R.string.ftp_on
    }

/** Why it stopped or did not start, then what is missing to start it now. */
private fun FtpSharing.problems(): List<Int> {
    val off = server as? FtpServerState.Off ?: return emptyList()
    val needsNetwork = R.string.ftp_needs_network.takeIf { hasNetwork == false }
    val needsFolder = R.string.ftp_needs_folder.takeIf { folder == null }
    return listOfNotNull(off.reason?.text(), needsNetwork, needsFolder)
}

@StringRes
private fun FtpOffReason.text(): Int? =
    when (this) {
        FtpOffReason.NetworkGone -> R.string.ftp_network_gone

        FtpOffReason.Idle -> R.string.ftp_idle

        FtpOffReason.System -> R.string.ftp_system

        FtpOffReason.NoLocalNetworkAccess -> R.string.ftp_no_access

        FtpOffReason.FolderUnavailable -> R.string.ftp_folder_unavailable

        FtpOffReason.Failed -> R.string.ftp_failed

        // The user stopped it, or the screen says what is missing for as long as it is.
        FtpOffReason.Stopped,
        FtpOffReason.NoNetwork,
        FtpOffReason.NoFolder,
        -> null
    }
