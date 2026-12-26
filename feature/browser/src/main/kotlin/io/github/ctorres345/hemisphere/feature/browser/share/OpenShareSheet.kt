package io.github.ctorres345.hemisphere.feature.browser.share

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Parcel
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.platform.ShareUriProvider
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.R
import io.github.ctorres345.hemisphere.feature.browser.tryStart

/**
 * Opens Android's share sheet for [sharing], once, and tells the ViewModel what came of it. Only while the
 * screen is in front, as for a file that opens in another app.
 */
@Composable
internal fun OpenShareSheet(
    sharing: Sharing?,
    shareUris: ShareUriProvider,
    onIntent: (BrowserIntent) -> Unit,
) {
    val current = sharing ?: return
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentOnIntent by rememberUpdatedState(onIntent)
    LaunchedEffect(current.id) {
        val what = current.what
        val uris = if (what.files.size > MOST_FILES_THAT_FIT) null else shareUris.shareableUris(what.paths)
        lifecycle.withResumed {
            val problem =
                when (uris) {
                    null -> ShareProblem.TooMany
                    is FsResult.Ok -> context.share(uris.value, what.mimeType)
                    is FsResult.Err -> ShareProblem.Failed(uris.error, single = what.files.size == 1)
                }
            currentOnIntent(BrowserIntent.FilesShared(current.id, problem))
        }
    }
}

/** A URI for each of [paths], or the first error: a share with a file missing would not be what the user chose. */
private suspend fun ShareUriProvider.shareableUris(paths: List<FsPath>): FsResult<List<Uri>> {
    val uris =
        paths.map { path ->
            when (val uri = shareableUri(path)) {
                is FsResult.Ok -> uri.value
                is FsResult.Err -> return uri
            }
        }
    return FsResult.Ok(uris)
}

/**
 * Opens the share sheet for [uris] and lends the app the user picks read access to them, never write. Null once
 * it is open. The sheet itself says when no app can take the files.
 */
private fun Context.share(
    uris: List<Uri>,
    mimeType: String,
): ShareProblem? {
    val sheet = Intent.createChooser(sendIntent(uris, mimeType), null)
    // This app takes files from others, but never its own.
    packageManager.getLaunchIntentForPackage(packageName)?.component?.let {
        sheet.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(it))
    }
    if (sheet.parcelSize() > MAX_INTENT_BYTES) return ShareProblem.TooMany
    val error =
        try {
            if (tryStart(sheet)) null else FsError.Unsupported
        } catch (
            @Suppress("SwallowedException") e: SecurityException, // the grant on the files' folder is gone
        ) {
            FsError.AccessDenied
        }
    return error?.let { ShareProblem.Failed(it, single = uris.size == 1) }
}

private fun sendIntent(
    uris: List<Uri>,
    mimeType: String,
): Intent {
    val send =
        if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.single())
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
    // The grant covers the URIs in the clip data, not those in the extras.
    val clip = ClipData(null, arrayOf(mimeType), ClipData.Item(uris.first()))
    uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
    send.clipData = clip
    return send.setType(mimeType).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}

private fun Intent.parcelSize(): Int {
    val parcel = Parcel.obtain()
    return try {
        writeToParcel(parcel, 0)
        parcel.dataSize()
    } finally {
        parcel.recycle()
    }
}

/** The message for a share sheet that did not open. */
@Composable
internal fun ShareProblem.text(): String =
    stringResource(
        when (this) {
            ShareProblem.TooMany -> R.string.share_too_many
            is ShareProblem.Failed -> if (single) error.textForOne() else error.textForMany()
        },
    )

private fun FsError.textForOne(): Int =
    when (this) {
        FsError.NotFound -> R.string.open_not_found
        FsError.VolumeUnavailable -> R.string.browser_error_volume_unavailable
        FsError.InternalStorageFull -> R.string.browser_error_internal_storage_full
        else -> R.string.share_failed
    }

private fun FsError.textForMany(): Int =
    when (this) {
        FsError.NotFound -> R.string.share_many_not_found
        FsError.VolumeUnavailable -> R.string.browser_error_volume_unavailable
        FsError.InternalStorageFull -> R.string.browser_error_internal_storage_full
        else -> R.string.share_many_failed
    }

/**
 * Android gives a process 1 MB for all it is being sent, and only half of that for the call that opens a screen.
 * Going over it closes the app or opens nothing, so this leaves room for what else is on its way.
 */
private const val MAX_INTENT_BYTES = 250_000

private const val MOST_FILES_THAT_FIT = 1_000
