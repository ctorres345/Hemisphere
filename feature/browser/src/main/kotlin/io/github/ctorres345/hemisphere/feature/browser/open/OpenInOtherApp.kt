package io.github.ctorres345.hemisphere.feature.browser.open

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.platform.ShareUriProvider
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.R
import io.github.ctorres345.hemisphere.feature.browser.tryStart

/**
 * Starts another app for [opening], once, and tells the ViewModel what came of it. Only while the screen
 * is in front: finding a file on a slow card must not put a window over the app the user went to. A tap
 * right after a start is the second half of a double tap, made before the other app covered the screen: it
 * opens nothing. An app file that may close the app while jobs run asks first ([InstallWarning]).
 */
@Composable
internal fun OpenInOtherApp(
    opening: FileOpening?,
    shareUris: ShareUriProvider,
    onIntent: (BrowserIntent) -> Unit,
) {
    val lastStart = remember { LastStart() }
    val current = opening ?: return
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentOnIntent by rememberUpdatedState(onIntent)
    var warned by rememberSaveable(current.id) { mutableStateOf(false) }
    if (!warned && remember(current.id) { current.mayStopJobs(context) }) {
        InstallWarning(
            onContinue = { warned = true },
            onDismiss = { currentOnIntent(BrowserIntent.FileOpened(current.id, problem = null)) },
        )
        return
    }
    LaunchedEffect(current.id) {
        if (lastStart.isRecent()) {
            currentOnIntent(BrowserIntent.FileOpened(current.id, problem = null))
            return@LaunchedEffect
        }
        val uri = shareUris.shareableUri(current.file.path)
        lifecycle.withResumed {
            val problem =
                when (uri) {
                    is FsResult.Ok -> context.view(uri.value, current.file.mimeType, current.file.choose)
                    is FsResult.Err -> OpenProblem.Failed(uri.error)
                }
            if (problem == null) lastStart.mark()
            currentOnIntent(BrowserIntent.FileOpened(current.id, problem))
        }
    }
}

/** When this screen last started another app. */
private class LastStart {
    private var at: Long? = null

    fun mark() {
        at = SystemClock.uptimeMillis()
    }

    fun isRecent(): Boolean = at?.let { SystemClock.uptimeMillis() - it < DOUBLE_TAP_MS } == true

    private companion object {
        const val DOUBLE_TAP_MS = 1_000L
    }
}

/**
 * Opens [uri] in the user's default app for [mimeType], or lets them pick one: Android asks when there is no
 * default, and always with [choose]. The app gets read access to [uri], never write. Null once started.
 */
internal fun Context.view(
    uri: Uri,
    mimeType: String,
    choose: Boolean,
): OpenProblem? {
    val view =
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, mimeType)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // The chooser opens even with nothing to offer, so without a known app Android is asked directly.
    val offers = choose && view.resolveActivity(packageManager) != null
    return try {
        if (tryStart(if (offers) Intent.createChooser(view, null) else view)) null else OpenProblem.NoApp
    } catch (
        @Suppress("SwallowedException") e: SecurityException, // the grant on the file's folder is gone
    ) {
        OpenProblem.Failed(FsError.AccessDenied)
    }
}

/** The message for a file that did not open; the ones about a folder do not fit. */
@Composable
internal fun OpenProblem.text(): String =
    stringResource(
        when (this) {
            OpenProblem.NoApp -> R.string.open_no_app
            OpenProblem.Failed(FsError.NotFound) -> R.string.open_not_found
            OpenProblem.Failed(FsError.VolumeUnavailable) -> R.string.browser_error_volume_unavailable
            OpenProblem.Failed(FsError.InternalStorageFull) -> R.string.browser_error_internal_storage_full
            is OpenProblem.Failed -> R.string.open_failed
        },
    )
