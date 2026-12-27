package io.github.ctorres345.hemisphere.feature.browser.details

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode.Companion.Keyboard
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.SheetGrab
import io.github.ctorres345.hemisphere.core.designsystem.ThemeStyle
import io.github.ctorres345.hemisphere.core.domain.details.ChecksumKind
import io.github.ctorres345.hemisphere.core.domain.details.ChecksumProgress
import io.github.ctorres345.hemisphere.core.domain.details.Checksums
import io.github.ctorres345.hemisphere.core.domain.details.ItemsTotal
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FileFacts
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.feature.browser.locatedIn
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.places.PlacesSamples
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.time.Instant
import java.util.TimeZone

/**
 * Goldens of what the details sheet holds (HEM-147), on a phone and a handheld, by touch and with the gamepad's focus:
 * a video, a folder that is still counted, a read under way, and checksums that match or do not. Linux renders only,
 * recorded by CI; see `BrowserScreenshotTest` for how to re-record.
 */
@OptIn(ExperimentalComposeUiApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-port-hdpi")
class DetailsScreenshotTest(
    private val style: ThemeStyle,
) {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun fixTheClock() = TimeZone.setDefault(TimeZone.getTimeZone("UTC"))

    @Test
    fun videoPhone() = capture("video_phone", VIDEO)

    @Test
    @Config(qualifiers = "w320dp-h1200dp-port-hdpi", fontScale = 2f)
    fun largeText() = capture("large_text_phone", VIDEO)

    @Test
    fun matchPhone() = capture("match_phone", VIDEO.copy(checksums = DONE, expected = "CBF4 3926"))

    @Test
    fun folderPhoneGamepad() = capture("folder_phone_gamepad", FOLDER, InputMode.Gamepad)

    @Test
    @Config(qualifiers = HANDHELD)
    fun readingHandheld() = capture("reading_handheld", ROM.copy(checksums = READING))

    @Test
    @Config(qualifiers = HANDHELD)
    fun noMatchHandheldGamepad() =
        capture(
            "no_match_handheld_gamepad",
            ROM.copy(checksums = DONE, expected = "cbf43927"),
            InputMode.Gamepad,
        )

    private fun capture(
        name: String,
        details: Details,
        mode: InputMode = InputMode.Touch,
    ) {
        val onHandheld = "handheld" in name
        compose.setContent {
            val modes = LocalInputModeManager.current
            LaunchedEffect(modes) { if (mode.showsFocus) modes.requestInputMode(Keyboard) }
            CompositionLocalProvider(LocalInputMode provides mode) {
                HemisphereTheme(style = style) { InSheet(onHandheld, details) }
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/Details_${name}_${style.name.lowercase()}.png",
            roborazziOptions =
                RoborazziOptions(
                    compareOptions =
                        RoborazziOptions.CompareOptions(
                            imageComparator = SimpleImageComparator(maxDistance = 0f),
                            changeThreshold = 0f,
                        ),
                ),
        )
    }

    /** As `SheetWindow` shows it, but in this window, which the picture is of. */
    @Composable
    private fun InSheet(
        onHandheld: Boolean,
        details: Details,
    ) {
        Box(
            Modifier.fillMaxSize().background(HemisphereTheme.colors.surfaceCanvas),
            contentAlignment = if (onHandheld) Alignment.Center else Alignment.BottomCenter,
        ) {
            Surface(
                shape = HemisphereShapes.sheet,
                color = HemisphereTheme.colors.surfaceOverlay,
                contentColor = HemisphereTheme.colors.textPrimary,
            ) {
                val onDialog = Modifier.width(HemisphereSizes.sheetWidth).padding(top = HemisphereSpacing.l)
                Column(
                    if (onHandheld) onDialog else Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (!onHandheld) SheetGrab()
                    DetailsSheetContent(details, PlacesSamples.state(PaneLayout.Single).volumes, onIntent = {})
                }
            }
        }
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun parameters(): List<Array<Any>> = ThemeStyle.entries.map { arrayOf<Any>(it) }

        private const val HANDHELD = "w960dp-h540dp-land-hdpi"
        private const val VIDEO_BYTES = 734_003_200L
        private const val ROM_BYTES = 32_212_254_720L
        private val DAY = Instant.parse("2026-12-24T18:30:00Z")

        private fun of(entry: Entry) =
            Details(PaneId.Left, PlacesSamples.home, listOf(entry).locatedIn(PlacesSamples.home))

        private val VIDEO =
            of(Entry("A holiday by the sea, the whole first day (part 2).mp4", Entry.Kind.File, VIDEO_BYTES, DAY))
                .copy(facts = FileFacts.Video(width = 1_920, height = 1_080, length = Duration.ofSeconds(4_325)))

        private val ROM = of(Entry("Pocket Racer Turbo (USA).iso", Entry.Kind.File, ROM_BYTES, DAY))

        private val FOLDER =
            of(Entry("Android", Entry.Kind.Folder, modified = DAY))
                .copy(total = ItemsTotal(files = 1_204, folders = 37, bytes = VIDEO_BYTES, leavesOutPrivate = true))

        private val READING = ChecksumProgress.Reading(read = VIDEO_BYTES * 11, total = ROM_BYTES)

        private val DONE =
            ChecksumProgress.Done(
                Checksums(
                    mapOf(
                        ChecksumKind.Crc32 to "cbf43926",
                        ChecksumKind.Md5 to "25f9e794323b453885f5181f1b624d0b",
                        ChecksumKind.Sha1 to "f7c3bc1d808e04732adf679965ccc34ca7ae3441",
                        ChecksumKind.Sha256 to "15e2b0d3c33891ebb0f1ef609ec419420c20e320ce94c65fbc8c3312448eb225",
                    ),
                ),
            )
    }
}
