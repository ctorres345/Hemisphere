package io.github.ctorres345.hemisphere.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The snackbar with a short message and one that wraps, in each theme. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34])
class SnackbarScreenshotTest(
    private val style: ThemeStyle,
) {
    @Test
    fun snackbar() {
        RuntimeEnvironment.setQualifiers(ScreenshotDevice.Phone.qualifiers)
        captureRoboImage(
            filePath = "src/test/screenshots/Snackbar_${style.name.lowercase()}.png",
            roborazziOptions = exactMatch(),
        ) {
            HemisphereTheme(style = style) {
                Column(Modifier.background(HemisphereTheme.colors.surfaceCanvas)) {
                    HemisphereSnackbar("Android keeps this folder private")
                    HemisphereSnackbar(
                        "Your change could not be saved. Check that the device has free space and try again.",
                    )
                }
            }
        }
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun parameters(): List<Array<Any>> = ThemeStyle.entries.map { arrayOf<Any>(it) }
    }
}
