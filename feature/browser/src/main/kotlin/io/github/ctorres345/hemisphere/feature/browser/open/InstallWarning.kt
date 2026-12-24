package io.github.ctorres345.hemisphere.feature.browser.open

import android.content.Context
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.ctorres345.hemisphere.core.designsystem.ConfirmAction
import io.github.ctorres345.hemisphere.core.designsystem.ConfirmDialog
import io.github.ctorres345.hemisphere.feature.browser.R

/**
 * Whether opening [this] can close the app while it has jobs. Android 11 closes an app as soon as the user lets it
 * install apps, which the first APK they open leads to; Android 12 no longer does (HEM-119, seen on emulators).
 */
internal fun FileOpening.mayStopJobs(context: Context): Boolean =
    hasActiveJobs &&
        file.mimeType == APK_TYPE &&
        Build.VERSION.SDK_INT == Build.VERSION_CODES.R &&
        !context.packageManager.canRequestPackageInstalls()

/** Says that the jobs may pause, before Android's installer opens. */
@Composable
internal fun InstallWarning(
    onContinue: () -> Unit,
    onDismiss: () -> Unit,
) {
    ConfirmDialog(
        title = stringResource(R.string.open_install_title),
        text = stringResource(R.string.open_install_text),
        action = ConfirmAction(stringResource(R.string.open_install_continue), onContinue),
        onDismiss = onDismiss,
    )
}

private const val APK_TYPE = "application/vnd.android.package-archive"
