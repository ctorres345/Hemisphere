package io.github.ctorres345.hemisphere.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every button on the screen's own color and on a dialog's, with the [focused] one in its ring there. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ButtonsScreenshotTest(
    private val style: ThemeStyle,
    private val focused: Kind,
) {
    enum class Kind { Filled, Gray, Plain }

    @Test
    fun buttons() {
        RuntimeEnvironment.setQualifiers(ScreenshotDevice.Phone.qualifiers)
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        captureRoboImage(
            filePath = "src/test/screenshots/Buttons_${focused.name.lowercase()}_${style.name.lowercase()}.png",
            roborazziOptions = exactMatch(),
        ) {
            CompositionLocalProvider(LocalInputMode provides InputMode.Gamepad) {
                HemisphereTheme(style = style) {
                    val focus = remember { FocusRequester() }
                    LaunchedEffect(Unit) { focus.requestFocus() }
                    Column {
                        Buttons(HemisphereTheme.colors.surfaceCanvas)
                        Buttons(HemisphereTheme.colors.surfaceOverlay, focus)
                    }
                }
            }
        }
    }

    @Composable
    private fun Buttons(
        surface: Color,
        focus: FocusRequester? = null,
    ) {
        Column(
            Modifier.background(surface).padding(HemisphereSpacing.l),
            verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.m),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.s)) {
                FilledButton("Paste here", {}, Modifier.ringOn(Kind.Filled, focus))
                GrayButton("Answer", {}, Modifier.ringOn(Kind.Gray, focus))
                GrayButton("Delete forever", {}, danger = true)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.s)) {
                FilledButton("Unlock", {}, enabled = false)
                PlainButton("Cancel", {}, Modifier.ringOn(Kind.Plain, focus))
                PlainButton("Clear", {}, quiet = true)
            }
        }
    }

    private fun Modifier.ringOn(
        kind: Kind,
        focus: FocusRequester?,
    ) = if (focus != null && kind == focused) focusRequester(focus) else this

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}-{1}")
        fun parameters(): List<Array<Any>> =
            ThemeStyle.entries.flatMap { style -> Kind.entries.map { arrayOf<Any>(style, it) } }
    }
}
