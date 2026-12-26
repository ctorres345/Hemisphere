package io.github.ctorres345.hemisphere

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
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
import androidx.lifecycle.DEFAULT_ARGS_KEY
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.MutableCreationExtras
import dagger.hilt.android.AndroidEntryPoint
import io.github.ctorres345.hemisphere.core.designsystem.FaceButtonLayout
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.InputReporter
import io.github.ctorres345.hemisphere.core.designsystem.LocalFaceButtonLayout
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputReporter
import io.github.ctorres345.hemisphere.core.domain.settings.ObserveSettingsUseCase
import io.github.ctorres345.hemisphere.core.fs.GrantRequest
import io.github.ctorres345.hemisphere.core.fs.GrantRequests
import io.github.ctorres345.hemisphere.core.fs.TreeGrants
import io.github.ctorres345.hemisphere.core.input.FaceButtonLayoutResolver
import io.github.ctorres345.hemisphere.core.input.GamepadActions
import io.github.ctorres345.hemisphere.core.input.GamepadInput
import io.github.ctorres345.hemisphere.core.input.GamepadWindow
import io.github.ctorres345.hemisphere.core.input.InputModeTracker
import io.github.ctorres345.hemisphere.core.input.LocalGamepadActions
import io.github.ctorres345.hemisphere.core.input.PopupWindow
import io.github.ctorres345.hemisphere.core.input.connectedGamepadVendorId
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.platform.FilePreviews
import io.github.ctorres345.hemisphere.core.platform.ShareUriProvider
import io.github.ctorres345.hemisphere.core.platform.TreePickerContract
import io.github.ctorres345.hemisphere.core.platform.TreePickerInput
import io.github.ctorres345.hemisphere.feature.browser.preview.LocalFilePreviews
import io.github.ctorres345.hemisphere.feature.crash.CrashReportHost
import io.github.ctorres345.hemisphere.feature.jobs.QueueHost
import io.github.ctorres345.hemisphere.jobs.AnswerRequest
import io.github.ctorres345.hemisphere.jobs.NotificationPermission
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * The only Activity. Hosts the app back stack ([HemisphereNavHost]) with the job queue's chip above every
 * screen ([QueueHost]), and offers the report of the last crash ([CrashReportHost]). It tracks the last input
 * used (touch, gamepad or keyboard), which it provides to the UI as [LocalInputMode]. The theme follows the saved
 * settings live ([HemisphereAppTheme]), with no Activity recreate. The splash screen stays up until that theme is
 * drawn ([SplashGate]).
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

    @Inject lateinit var previews: FilePreviews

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

    private val gamepadActions = GamepadActions()
    private val gamepad = GamepadInput(lifecycleScope, gamepadActions)

    /** The job whose question the notification's Answer button asked for, until it is shown. */
    private var askedFor by mutableStateOf<JobId?>(null)

    internal val inbox = Inbox(::finish)

    /** Without the intent's extras: every ViewModel would read them all, and another app may send broken ones. */
    override val defaultViewModelCreationExtras: CreationExtras
        get() = MutableCreationExtras(super.defaultViewModelCreationExtras).apply { set(DEFAULT_ARGS_KEY, Bundle()) }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().setKeepOnScreenCondition { !splashGate.isOpen }
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // A recreated Activity gets the intent it was started with again.
        if (savedInstanceState == null) askedFor = AnswerRequest.jobOf(intent)
        // What was sent, on the other hand, still waits for a folder, also after the process died.
        if (savedInstanceState?.getBoolean(RECEIVED_KEY) != true) inbox.take(intent)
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
            val buttons by remember { faceButtonLayout() }.collectAsStateWithLifecycle(FaceButtonLayout.Xbox)
            HemisphereAppTheme(settings = settings, onThemed = splashGate::open) {
                CompositionLocalProvider(
                    LocalInputMode provides mode,
                    LocalInputReporter provides popupInput,
                    LocalGamepadActions provides gamepadActions,
                    LocalFaceButtonLayout provides buttons,
                    LocalFilePreviews provides previews,
                ) {
                    QueueHost(
                        viewModel = hiltViewModel(),
                        askedFor = askedFor,
                        onAskedForShown = { askedFor = null },
                    ) { HemisphereNavHost(shareUris, inbox.sent) }
                    CrashReportHost(viewModel = hiltViewModel())
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        AnswerRequest.jobOf(intent)?.let { askedFor = it }
        // A recreated Activity reads what was sent from its intent.
        if (inbox.take(intent)) setIntent(intent)
    }

    /** The layout for the button hints. The buttons follow it from here, so the two cannot differ. */
    private fun faceButtonLayout() =
        FaceButtonLayoutResolver(
            observeSettings().map { it.faceButtons },
            connectedGamepadVendorId(this).onEach { gamepad.reset() },
        ).layout.onEach { gamepad.layout = it }

    private val gamepadWindow =
        object : GamepadWindow {
            override val view: View get() = window.decorView
            override val takesActions = true

            override fun send(event: KeyEvent) {
                dispatchToWindow(event)
            }

            override fun back() = onBackPressedDispatcher.onBackPressed()
        }

    /** Input from popup windows (menus), which skips this Activity's dispatch methods. */
    private val popupInput =
        object : InputReporter {
            override fun onKey(
                event: KeyEvent,
                view: View,
            ): Boolean {
                inputModes.onKey(event)
                return gamepad.onKey(event, PopupWindow(view))
            }

            override fun onPointer() = inputModes.onTouch()
        }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(INPUT_MODE_KEY, inputModes.mode.value.name)
        outState.putBoolean(RECEIVED_KEY, inbox.sent == null)
    }

    // Activity.dispatchKeyEvent is public platform API; androidx.core's ComponentActivity only marks its
    // own override restricted.
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        inputModes.onKey(event)
        return gamepad.onKey(event, gamepadWindow) || dispatchToWindow(event)
    }

    @SuppressLint("RestrictedApi") // Public platform API, as for dispatchKeyEvent.
    private fun dispatchToWindow(event: KeyEvent): Boolean = super.dispatchKeyEvent(event)

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // A menu or dialog opened, or the user left: a button held down is let go of elsewhere.
        if (!hasFocus) gamepad.reset()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        inputModes.onMotion(event)
        return super.dispatchTouchEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        inputModes.onMotion(event)
        gamepad.onMotion(event, window.decorView)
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
        const val RECEIVED_KEY = "received"
    }
}
