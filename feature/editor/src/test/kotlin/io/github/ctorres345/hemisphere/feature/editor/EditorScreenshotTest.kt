package io.github.ctorres345.hemisphere.feature.editor

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.requestFocus
import androidx.test.platform.app.InstrumentationRegistry
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.ThemeStyle
import io.github.ctorres345.hemisphere.core.domain.text.ReadOnlyReason
import io.github.ctorres345.hemisphere.core.domain.text.TextMatches
import io.github.ctorres345.hemisphere.core.model.LayoutPin
import io.github.ctorres345.hemisphere.core.model.Settings
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Goldens of the editor: reading, typing, find, a text that can only be read, the questions, and a file that did not
 * open. On a phone with touch and on a handheld with a gamepad, whose focus ring shows, also with Single pinned. Linux
 * renders only, recorded by CI: see docs/agents/screenshot-goldens.md.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class EditorScreenshotTest(
    private val device: Device,
    private val style: ThemeStyle,
) {
    enum class Device(
        val qualifiers: String,
        val input: InputMode,
        val landscapePin: LayoutPin = LayoutPin.Auto,
        val fileName: String,
    ) {
        Phone("w411dp-h914dp-port-hdpi", InputMode.Touch, fileName = "phone"),
        Handheld("w960dp-h540dp-land-hdpi", InputMode.Gamepad, fileName = "handheld"),
        HandheldSingle("w960dp-h540dp-land-hdpi", InputMode.Gamepad, LayoutPin.Single, "handheld_single"),
    }

    private val compose = createAndroidComposeRule<ComponentActivity>()

    /** The screen's size is set before the rule starts the activity. */
    @get:Rule
    val rules: TestRule =
        RuleChain
            .outerRule { base, _ ->
                object : Statement() {
                    override fun evaluate() {
                        RuntimeEnvironment.setQualifiers(device.qualifiers)
                        // Android gives a button no focus while the screen is in touch mode.
                        InstrumentationRegistry.getInstrumentation().setInTouchMode(device.input == InputMode.Touch)
                        base.evaluate()
                    }
                }
            }.around(compose)

    private val edited = EditorSamples.opened().edit(TextChange(EDIT_AT, removed = "vulkan", added = "gl"))

    private fun EditorUiState.edit(change: TextChange) = reduce(this, EditorResult.Edited(change, revision = 0))

    @Test
    fun reading() = capture("reading", EditorSamples.opened())

    @Test
    fun edited() = capture("edited", edited)

    @Test
    fun saveFocused() = capture("save_focused", edited) { compose.onNodeWithContentDescription("Save").requestFocus() }

    @Test
    fun find() {
        val text = EditorSamples.config
        val matches = TextMatches(Regex("video").findAll(text).map { it.range.first }.toList())
        val finding =
            listOf(
                FindResult.Opened(cursor = 0),
                FindResult.Typed("video"),
                FindResult.Found(text, "video", matches, jump = true),
                FindResult.Moved(by = 1),
            ).fold(EditorSamples.opened()) { state, result -> reduce(state, EditorResult.Find(result)) }
        capture("find", finding) { compose.onNodeWithContentDescription("Next match").requestFocus() }
    }

    @Test
    fun readOnly() = capture("read_only", EditorSamples.opened(readOnly = ReadOnlyReason.TooLarge))

    @Test
    fun unsaved() = capture("unsaved", edited.copy(question = EditorQuestion.Unsaved))

    @Test
    fun changed() = capture("changed", edited.copy(question = EditorQuestion.Changed))

    @Test
    fun cannotEncode() = capture("cannot_encode", edited.copy(question = EditorQuestion.CannotEncode(SaveAs.File)))

    @Test
    fun notText() = capture("not_text", reduce(EditorSamples.unread, EditorResult.NotOpened(OpenProblem.NotText)))

    private fun capture(
        name: String,
        state: EditorUiState,
        prepare: () -> Unit = {},
    ) {
        assumeTrue(device != Device.HandheldSingle || name in SINGLE_PIN_GOLDENS)
        val pinned = state.copy(settings = Settings(layoutPinLandscape = device.landscapePin))
        compose.setContent {
            CompositionLocalProvider(LocalInputMode provides device.input) {
                HemisphereTheme(style = style) { EditorScreen(pinned, onIntent = {}) }
            }
        }
        compose.waitForIdle()
        if (device.input == InputMode.Gamepad) prepare()
        compose.waitForIdle()
        captureScreenWithDialogs("Editor_${name}_${device.fileName}_${style.name.lowercase()}")
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureScreenWithDialogs(name: String) =
        captureScreenRoboImage(
            filePath = "src/test/screenshots/$name.png",
            roborazziOptions =
                RoborazziOptions(
                    compareOptions =
                        RoborazziOptions.CompareOptions(
                            imageComparator = SimpleImageComparator(maxDistance = 0f),
                            changeThreshold = 0f,
                        ),
                ),
        )

    companion object {
        private val SINGLE_PIN_GOLDENS = setOf("reading", "find")

        /** Where the value of the first setting is. */
        private const val EDIT_AT = 37

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}-{1}")
        fun parameters(): List<Array<Any>> =
            Device.entries.flatMap { device -> ThemeStyle.entries.map { style -> arrayOf<Any>(device, style) } }
    }
}
