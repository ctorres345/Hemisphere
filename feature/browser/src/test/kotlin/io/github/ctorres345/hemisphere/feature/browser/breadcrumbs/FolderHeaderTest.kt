package io.github.ctorres345.hemisphere.feature.browser.breadcrumbs

import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The title of a Dual pane: the open folder's name, the folders above it and how much it holds. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34], qualifiers = "w480dp-h320dp-land-hdpi")
class FolderHeaderTest {
    @get:Rule
    val compose = createComposeRule()

    private val card = Volume(VolumeId("v"), "SD card", Volume.Kind.SdCard)
    private val root = FsPath.root(card.id)
    private val roms = root.child("ROMs")
    private val opened = mutableListOf<FsPath>()
    private val focus = HeaderFocus(rows = FocusRequester())
    private var copies = 0

    private fun show(
        folder: FsPath,
        items: Int? = 24,
        volume: Volume? = card,
    ) = compose.setContent {
        HemisphereTheme {
            FolderHeader(
                info = HeaderInfo(crumbsOf(folder, volume), volume?.kind, items),
                onOpen = { opened += it },
                onPathCopied = { copies++ },
                focus = focus,
            )
        }
    }

    @Test
    fun `the open folder is a heading under buttons for the folders above it`() {
        show(roms.child("GBA"))

        compose.onNodeWithText("GBA").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        compose.onNodeWithContentDescription("24 items").assertIsDisplayed()
        compose.onNodeWithText("ROMs").performClick()
        compose.onNodeWithText("SD card").performClick()
        assertEquals(listOf(roms, root), opened)
    }

    @Test
    fun `the root of a storage says what storage it is`() {
        show(root)

        compose.onNodeWithText("SD card").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        compose.onNodeWithText("Removable storage").assertIsDisplayed()
    }

    @Test
    fun `no count shows while it is not known`() {
        show(roms, items = null)

        compose.onNodeWithText("item", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("item", substring = true).assertDoesNotExist()
    }

    @Test
    fun `an unnamed storage still shows its count`() {
        show(root, items = 1, volume = null)

        compose.onNodeWithText("Storage").assertIsDisplayed()
        compose.onNodeWithContentDescription("1 item").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [32])
    fun `holding a folder of the path copies the path and opens nothing`() {
        show(roms.child("GBA"))

        compose.onNodeWithText("ROMs").performTouchInput { longClick() }
        compose.waitForIdle()

        assertEquals(1, copies)
        assertEquals(emptyList<FsPath>(), opened)
    }

    @Test
    @Config(sdk = [32])
    fun `holding the name copies the path`() {
        show(roms)

        compose.onNodeWithText("ROMs").performTouchInput { longClick() }
        compose.waitForIdle()

        assertEquals(1, copies)
    }
}
