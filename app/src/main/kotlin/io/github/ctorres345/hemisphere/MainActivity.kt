package io.github.ctorres345.hemisphere

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dagger.hilt.android.AndroidEntryPoint
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.InputReporter
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputReporter
import io.github.ctorres345.hemisphere.core.domain.settings.ObserveSettingsUseCase
import io.github.ctorres345.hemisphere.core.fs.GrantRequest
import io.github.ctorres345.hemisphere.core.fs.GrantRequests
import io.github.ctorres345.hemisphere.core.fs.TreeGrants
import io.github.ctorres345.hemisphere.core.input.InputModeTracker
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.platform.ShareUriProvider
import io.github.ctorres345.hemisphere.core.platform.TreePickerContract
import io.github.ctorres345.hemisphere.core.platform.TreePickerInput
import io.github.ctorres345.hemisphere.feature.jobs.QueueHost
import io.github.ctorres345.hemisphere.jobs.AnswerRequest
import io.github.ctorres345.hemisphere.jobs.NotificationPermission
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * The only Activity. Hosts the app back stack ([HemisphereNavHost]) with the job queue's chip above every
 * screen ([QueueHost]). It tracks the last input used (touch, gamepad or keyboard), which it provides to the
 * UI as [LocalInputMode]. The theme follows the saved settings live ([HemisphereAppTheme]), with no Activity
 * recreate. The splash screen stays up until that theme is drawn ([SplashGate]).
 *
 * It also owns the SAF tree picker: while started it launches the picker for each
 * [GrantRequests] request, one at a time, and hands the picked tree to [TreeGrants]. A result that
 * comes back to a recreated Activity is still accepted, because the launcher is registered again in
 * `onCreate` under the same key.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var observeSettings: ObserveSettingsUseCase

    @Inject lateinit var grantRequests: GrantRequests

    @Inject lateinit var treeGrants: TreeGrants

    @Inject lateinit var rootGrantPrompts: RootGrantPrompts

    @Inject lateinit var shareUris: ShareUriProvider

    @Inject lateinit var notificationPermission: NotificationPermission

    private var pickerClosed: CompletableDeferred<Unit>? = null

    private val treePicker =
        registerForActivityResult(TreePickerContract()) { uri ->
            pickerClosed?.complete(Unit)
            if (uri != null) lifecycleScope.launch { treeGrants.accept(uri.toString()) }
        }

    private val notificationPrompt = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    private val splashGate = SplashGate()

    private lateinit var inputModes: InputModeTracker

    /** The job whose question the notification's Answer button asked for, until it is shown. */
    private var askedFor by mutableStateOf<JobId?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().setKeepOnScreenCondition { !splashGate.isOpen }
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // A recreated Activity gets the intent it was started with again.
        if (savedInstanceState == null) askedFor = AnswerRequest.jobOf(intent)
        // Attaching a keyboard recreates the Activity: keep the mode, so the ring does not blink off.
        val saved = savedInstanceState?.getString(INPUT_MODE_KEY)
        inputModes = InputModeTracker(InputMode.entries.firstOrNull { it.name == saved } ?: InputMode.Touch)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { rootGrantPrompts.run() }
                launch { notificationPermission.askOnFirstJob(this@MainActivity, notificationPrompt) }
                grantRequests.requests.collect { request ->
                    val done = CompletableDeferred<Unit>().also { pickerClosed = it }
                    try {
                        treePicker.launch(request.toPickerInput())
                        done.await()
                    } catch (
                        @Suppress("SwallowedException") e: ActivityNotFoundException, // no picker on this device
                    ) {
                        pickerClosed = null
                    }
                }
            }
        }
        setContent {
            val mode by inputModes.mode.collectAsStateWithLifecycle()
            val settings = remember { splashGate.settingsOrDefaults(observeSettings()) }
            HemisphereAppTheme(settings = settings, onThemed = splashGate::open) {
                CompositionLocalProvider(LocalInputMode provides mode, LocalInputReporter provides popupInput) {
                    QueueHost(
                        viewModel = hiltViewModel(),
                        askedFor = askedFor,
                        onAskedForShown = { askedFor = null },
                    ) { HemisphereNavHost(shareUris) }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        AnswerRequest.jobOf(intent)?.let { askedFor = it }
    }

    /** Input from popup windows (menus), which skips this Activity's dispatch methods. */
    private val popupInput =
        object : InputReporter {
            override fun onKey(event: KeyEvent) = inputModes.onKey(event)

            override fun onPointer() = inputModes.onTouch()
        }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(INPUT_MODE_KEY, inputModes.mode.value.name)
    }

    // Activity.dispatchKeyEvent is public platform API; androidx.core's ComponentActivity only marks its
    // own override restricted. The event goes on to super unchanged.
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        inputModes.onKey(event)
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        inputModes.onMotion(event)
        return super.dispatchTouchEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        inputModes.onMotion(event)
        return super.dispatchGenericMotionEvent(event)
    }

    private fun GrantRequest.toPickerInput(): TreePickerInput =
        when (this) {
            GrantRequest.PickFolder -> TreePickerInput()

            // A removable volume's id is its file-system UUID; a saved id finds no volume and gets the plain picker.
            is GrantRequest.VolumeRoot -> TreePickerInput(volumeUuid = volume.value)
        }

    private companion object {
        const val INPUT_MODE_KEY = "input_mode"
    }
}
