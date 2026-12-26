package io.github.ctorres345.hemisphere.feature.ftp

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSnackbarHost
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.ScreenTopBar
import io.github.ctorres345.hemisphere.core.designsystem.showOnce
import io.github.ctorres345.hemisphere.core.model.Orientation
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.core.model.layoutFor

/**
 * Stateless: state in, intents out. A list like Settings: whether the folder is shared now with Start or Stop, what to
 * type on the computer while it is, what the user can change, and how to connect. The folder picker takes its place
 * while it is open.
 */
@Composable
fun FtpScreen(
    state: FtpUiState,
    onIntent: (FtpIntent) -> Unit,
    exits: FtpExits,
    modifier: Modifier = Modifier,
) {
    val snackbars = remember { SnackbarHostState() }
    ShowMessage(state.message, snackbars, onIntent)
    if (state.password != null) KeepOutOfScreenshots()
    CopyPassword(state.copying, onIntent)
    var snackbarHeight by remember { mutableIntStateOf(0) }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val wide = maxWidth >= HemisphereSizes.dualMinWidth
        // Nothing before the saved values are read, so the bar never changes height and no row flashes the default.
        val dual = state.settings?.let { layoutFor(it.pinFor(currentOrientation()), wide) == PaneLayout.Dual }
        Scaffold(
            topBar = {
                val title = if (state.picker == null) R.string.ftp_title else R.string.ftp_pick_title
                val onBack = if (state.picker == null) exits.onBack else ({ onIntent(UP) })
                if (dual != null) ScreenTopBar(stringResource(title), dual, onBack)
            },
            snackbarHost = { HemisphereSnackbarHost(snackbars, Modifier.onSizeChanged { snackbarHeight = it.height }) },
            contentWindowInsets = WindowInsets.safeDrawing,
        ) { padding ->
            if (dual != null) {
                ListOrPicker(
                    state = state,
                    onIntent = onIntent,
                    exits = exits,
                    wide = wide,
                    modifier =
                        Modifier
                            .padding(padding)
                            .consumeWindowInsets(padding)
                            .fillMaxSize()
                            // The list ends above the snackbar, so its last rows can still be reached.
                            .padding(bottom = with(LocalDensity.current) { snackbarHeight.toDp() }),
                )
            }
        }
    }
}

/** Lines up with the top bar's title on a wide screen. */
internal fun Modifier.sideMargin(wide: Boolean): Modifier =
    if (wide) padding(horizontal = HemisphereSpacing.xl) else this

@Composable
private fun ListOrPicker(
    state: FtpUiState,
    onIntent: (FtpIntent) -> Unit,
    exits: FtpExits,
    wide: Boolean,
    modifier: Modifier = Modifier,
) {
    val picker = state.picker
    // Where the focus still has to go: once when the screen opens, and once each time the picker closes.
    var start by rememberSaveable { mutableStateOf<StartFocus?>(StartFocus.Button) }
    LaunchedEffect(picker != null) { if (picker != null) start = StartFocus.Folder }
    if (picker != null) {
        BackHandler { onIntent(UP) }
        FolderPickerPage(picker, { onIntent(FtpIntent.Picker(it)) }, modifier.sideMargin(wide))
    } else if (state.sharing != null) {
        FtpSections(state, state.sharing, onIntent, exits, start, { start = null }, wide, modifier)
    }
}

private val UP = FtpIntent.Picker(PickerIntent.Up)

@Composable
private fun ShowMessage(
    message: FtpMessage?,
    snackbars: SnackbarHostState,
    onIntent: (FtpIntent) -> Unit,
) {
    val number = message?.number ?: return
    val text = stringResource(message.kind.text())
    val currentOnIntent by rememberUpdatedState(onIntent)
    val context = LocalContext.current
    LaunchedEffect(number) {
        snackbars.showOnce(context, text) { currentOnIntent(FtpIntent.MessageShown(number)) }
    }
}

@StringRes
private fun FtpMessage.Kind.text(): Int =
    when (this) {
        FtpMessage.Kind.NotSaved -> R.string.ftp_not_saved
        FtpMessage.Kind.NoPassword -> R.string.ftp_no_password
        FtpMessage.Kind.NewPassword -> R.string.ftp_new_password_made
        FtpMessage.Kind.Copied -> R.string.ftp_copied
        FtpMessage.Kind.StopFirst -> R.string.ftp_stop_first
    }

@Composable
private fun currentOrientation(): Orientation =
    if (LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE) {
        Orientation.Landscape
    } else {
        Orientation.Portrait
    }
