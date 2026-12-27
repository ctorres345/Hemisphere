package io.github.ctorres345.hemisphere.feature.browser.access

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.core.app.ActivityCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ctorres345.hemisphere.core.designsystem.Accent
import io.github.ctorres345.hemisphere.core.designsystem.FilledButton
import io.github.ctorres345.hemisphere.core.designsystem.GrayButton
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.PlainButton
import io.github.ctorres345.hemisphere.core.designsystem.ThemeStyle
import io.github.ctorres345.hemisphere.core.designsystem.ThemeStylePreviews
import io.github.ctorres345.hemisphere.core.domain.files.LimitedBrowsing
import io.github.ctorres345.hemisphere.core.model.StorageAccessState
import io.github.ctorres345.hemisphere.feature.browser.R
import io.github.ctorres345.hemisphere.feature.browser.findActivity

private val runtimePermissions =
    arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)

@Composable
fun AccessRoute(
    viewModel: AccessViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    AccessPages(launch = state.launch, onIntent = viewModel::onIntent)
    AccessScreen(state = state, onIntent = viewModel::onIntent, modifier = modifier)
}

/** Draws nothing: opens the system page [launch] asks for, because that needs a Context. */
@Composable
fun AccessPages(
    launch: AccessLaunch?,
    onIntent: (AccessIntent) -> Unit,
) {
    val currentOnIntent by rememberUpdatedState(onIntent)
    val context = LocalContext.current
    val permissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
            // A cancelled request returns no results: neither a grant nor a denial, so the state stays.
            if (results.isEmpty()) return@rememberLauncherForActivityResult
            // After a denial the rationale flag is false only when the system will not ask again.
            val canAskAgain =
                context.findActivity()?.let {
                    ActivityCompat.shouldShowRequestPermissionRationale(it, runtimePermissions.first())
                } ?: true
            currentOnIntent(AccessIntent.PermissionResult(results.values.all { it }, canAskAgain))
        }
    LaunchedEffect(launch) {
        if (launch == null) return@LaunchedEffect
        when (launch.target(Build.VERSION.SDK_INT)) {
            AccessTarget.RuntimePermission -> permissionLauncher.launch(runtimePermissions)
            AccessTarget.AllFilesSettings -> context.openAllFilesSettings()
            AccessTarget.AppSettings -> context.openAppSettings()
        }
        currentOnIntent(AccessIntent.LaunchHandled)
    }
}

/**
 * Stateless: state in, intents out. The app's own drawing, what it asks for and why, and the ways to go
 * on, each less strong than the one above it. It scrolls, since that does not fit a phone held sideways.
 */
@Composable
fun AccessScreen(
    state: AccessUiState,
    onIntent: (AccessIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val needsSettings = state.access == StorageAccessState.NeedsSettings
    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(HemisphereSpacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.m, Alignment.CenterVertically),
        ) {
            AppDrawing()
            WhatIsNeeded(needsSettings)
            val wide = Modifier.widthIn(max = HemisphereSizes.sheetWidth).fillMaxWidth()
            FilledButton(
                text = stringResource(if (needsSettings) R.string.access_open_settings else R.string.access_grant),
                onClick = { onIntent(AccessIntent.GrantClicked) },
                modifier = wide,
            )
            GrayButton(
                text = stringResource(R.string.access_pick_folder),
                onClick = { onIntent(AccessIntent.PickFolderClicked) },
                modifier = wide,
            )
            if (state.limited == LimitedBrowsing.Offered) {
                PlainButton(
                    text = stringResource(R.string.access_continue),
                    onClick = { onIntent(AccessIntent.ContinueClicked) },
                    quiet = true,
                )
            }
        }
    }
}

@Composable
private fun WhatIsNeeded(needsSettings: Boolean) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.xs),
    ) {
        Text(
            text = stringResource(R.string.access_title),
            style = HemisphereTheme.typography.title,
            color = HemisphereTheme.colors.textPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text =
                stringResource(
                    if (needsSettings) R.string.access_reason_settings else R.string.access_reason,
                ),
            style = HemisphereTheme.typography.body,
            color = HemisphereTheme.colors.textSecondary,
            textAlign = TextAlign.Center,
        )
    }
}

/** The drawing of the app's icon, in the two accents it is made of, whatever accent the user picked. */
@Composable
private fun AppDrawing(modifier: Modifier = Modifier) {
    val accents = HemisphereTheme.colors.accents
    Box(modifier) {
        Icon(
            painter = painterResource(R.drawable.ic_access_sun),
            contentDescription = null,
            tint = accents.getValue(Accent.Orange).fill,
        )
        Icon(
            painter = painterResource(R.drawable.ic_access_lists),
            contentDescription = null,
            tint = accents.getValue(Accent.Blue).fill,
        )
    }
}

@Composable
private fun AccessPreview(
    style: ThemeStyle,
    state: AccessUiState,
) {
    HemisphereTheme(style = style) { AccessScreen(state = state, onIntent = {}) }
}

@Preview
@Composable
private fun AccessScreenDeniedPreview(
    @PreviewParameter(ThemeStylePreviews::class) style: ThemeStyle,
) {
    AccessPreview(style, AccessUiState(access = StorageAccessState.Denied))
}

@Preview
@Composable
private fun AccessScreenNeedsSettingsPreview(
    @PreviewParameter(ThemeStylePreviews::class) style: ThemeStyle,
) {
    AccessPreview(style, AccessUiState(access = StorageAccessState.NeedsSettings))
}
