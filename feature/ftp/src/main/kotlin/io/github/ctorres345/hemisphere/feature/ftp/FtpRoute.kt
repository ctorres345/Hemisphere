package io.github.ctorres345.hemisphere.feature.ftp

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import android.provider.Settings as AndroidSettings

/** "Share over Wi-Fi" bound to its ViewModel. It asks for what Android wants before the server starts. */
@Composable
fun FtpRoute(
    viewModel: FtpViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = LocalActivity.current
    // Whatever the user answers: without access to the network the server says so, and the screen what to do.
    val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) { viewModel.onIntent(FtpIntent.Start) }
    FtpScreen(
        state = state,
        onIntent = viewModel::onIntent,
        exits =
            FtpExits(
                onBack = onBack,
                onStart = {
                    val missing =
                        context.missingPermissions { activity?.shouldShowRequestPermissionRationale(it) == true }
                    if (missing.isEmpty()) viewModel.onIntent(FtpIntent.Start) else ask.launch(missing)
                },
                onOpenAppSettings = { context.openAppSettings() },
            ),
        modifier = modifier,
    )
}

/** What the screen leaves to its route. [onStart] is a press on Start, before Android asks anything. */
class FtpExits(
    val onBack: () -> Unit = {},
    val onStart: () -> Unit = {},
    val onOpenAppSettings: () -> Unit = {},
)

/** What to ask for at a start. Without the notification the server works too, so the app asks for that only once. */
@SuppressLint("InlinedApi") // A name only.
private fun Context.missingPermissions(refusedOnce: (String) -> Boolean): Array<String> =
    startPermissions(Build.VERSION.SDK_INT)
        .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        .filterNot { it == Manifest.permission.POST_NOTIFICATIONS && refusedOnce(it) }
        .toTypedArray()

/** The permissions a start needs on Android version [sdk]: to talk to devices nearby, and for the Stop button. */
@SuppressLint("InlinedApi") // Names only, and each from the version that has it.
internal fun startPermissions(sdk: Int): List<String> =
    listOfNotNull(
        Manifest.permission.ACCESS_LOCAL_NETWORK.takeIf { sdk >= Build.VERSION_CODES.CINNAMON_BUN },
        Manifest.permission.POST_NOTIFICATIONS.takeIf { sdk >= Build.VERSION_CODES.TIRAMISU },
    )

/** Does nothing on a device without that page. */
private fun Context.openAppSettings() {
    val page = Uri.fromParts("package", packageName, null)
    try {
        startActivity(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, page))
    } catch (
        @Suppress("SwallowedException") e: ActivityNotFoundException,
    ) {
        return
    }
}

/** While this is on the screen, screenshots, screen recordings and the list of recent apps show nothing of it. */
@Composable
internal fun KeepOutOfScreenshots() {
    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

/** Puts the password on the clipboard once it is read, marked so that Android does not show it. */
@Composable
internal fun CopyPassword(
    copying: PasswordCopy?,
    onIntent: (FtpIntent) -> Unit,
) {
    val copy = rememberCopy(onIntent)
    LaunchedEffect(copying) { if (copying != null) copy(copying.text, true) }
}

/** Copies a text; true for one that is secret. */
@SuppressLint("InlinedApi") // Only a name: Android before 13 does not read it, but some keyboards do.
@Composable
internal fun rememberCopy(onIntent: (FtpIntent) -> Unit): (String, Boolean) -> Unit {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val currentOnIntent by rememberUpdatedState(onIntent)
    return remember(clipboard, scope) {
        { text, secret ->
            scope.launch {
                val clip = ClipData.newPlainText(null, text)
                if (secret) {
                    clip.description.extras =
                        PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
                }
                clipboard.setClipEntry(ClipEntry(clip))
                // Android 13 and newer say so themselves.
                currentOnIntent(FtpIntent.Copied(told = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU))
            }
        }
    }
}
