package io.github.ctorres345.hemisphere.feature.browser.details

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.requestFocus
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.domain.details.ChecksumProgress
import io.github.ctorres345.hemisphere.core.domain.details.ItemsTotal
import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FileFacts
import io.github.ctorres345.hemisphere.core.model.insideArchive
import io.github.ctorres345.hemisphere.feature.browser.gamepad.GamepadScreenFixture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

/** The details sheet, opened from a row's menu and for a selection, by touch and with a gamepad (HEM-147). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-hdpi")
class DetailsScreenTest : GamepadScreenFixture() {
    private val details get() = viewModel.state.value.details

    @Before
    fun addFiles() {
        provider.addFolder(home, folder("ROMs"), file("photo.jpg", size = 9))
        provider.putFile(home.child("photo.jpg"), "123456789".toByteArray())
        provider.addFolder(home.child("ROMs"), file("a.zip", size = 100), file("b.zip", size = 20))
        facts["photo.jpg"] = FileFacts.Picture(width = 4_000, height = 3_000)
    }

    private fun openDetails(name: String) {
        row(name).requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_X)
        compose.onNodeWithText("Details").requestFocus()
        pressInPopup(Key.ButtonA)
        settle()
    }

    @Test
    fun `a file's details say its place, type, size and what is inside it`() {
        show()
        openDetails("photo.jpg")

        mapOf("Type" to "Picture (JPG)", "Size" to "9 B", "Picture" to "4000 × 3000").forEach { (label, value) ->
            compose.onNode(hasText(label) and hasText(value)).performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun `a value is beside its label`() {
        show()
        openDetails("photo.jpg")

        val (label, value) = boundsOf("Type", "Picture (JPG)")
        assertTrue(value.left > label.right)
        assertTrue(value.top < label.bottom)
    }

    @Test
    @Config(fontScale = 2f)
    fun `with very large text a value is under its label`() {
        show()
        openDetails("photo.jpg")

        val (label, value) = boundsOf("Type", "Picture (JPG)")
        assertEquals(label.left, value.left)
        assertTrue(value.top >= label.bottom)
    }

    private fun boundsOf(vararg texts: String) =
        texts.map { compose.onNodeWithText(it, useUnmergedTree = true).performScrollTo().getBoundsInRoot() }

    @Test
    fun `a folder's details count what it holds`() {
        show()
        openDetails("ROMs")

        assertEquals(ItemsTotal(files = 2, bytes = 120, complete = true), details?.total)
        compose.onNodeWithText("2 files").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `a selection's details count all of it`() {
        show()
        listOf("ROMs", "photo.jpg").forEach {
            row(it).requestFocus()
            press(KeyEvent.KEYCODE_BUTTON_Y)
        }
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("Details").performClick()
        settle()

        compose.onNodeWithText("3 files, 1 folder").assertIsDisplayed()
        assertEquals(ItemsTotal(files = 3, folders = 1, bytes = 129, complete = true), details?.total)
    }

    @Test
    fun `with a gamepad the checksums are read, and focus goes to the first of them`() {
        show()
        openDetails("photo.jpg")
        compose.onNodeWithText("Calculate").requestFocus()
        pressInPopup(Key.ButtonA)
        settle()

        compose.onNodeWithText("cbf43926").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Copy CRC32").assertIsFocused()

        // A tap on the field, then a key: the field keeps the focus.
        mode = InputMode.Touch
        compose.onNode(hasSetTextAction()).performScrollTo().requestFocus()
        settle()
        mode = InputMode.Gamepad
        settle()
        compose.onNode(hasSetTextAction()).assertIsFocused()
    }

    @Test
    fun `a checksum the user has is compared in words`() {
        show()
        openDetails("photo.jpg")
        compose.onNodeWithText("Calculate").performScrollTo().performClick()
        settle()

        compose.onNode(hasSetTextAction()).performScrollTo().performTextReplacement(" CBF4 3926")
        settle()
        compose.onNodeWithText("Match. It is the CRC32 of this file.").performScrollTo().assertIsDisplayed()

        compose.onNode(hasSetTextAction()).performTextReplacement("cbf43927")
        settle()
        compose.onNodeWithText("No match. This file has other checksums.").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `a file inside an archive has its details and checksums too`() {
        val inside = home.child("b.zip").insideArchive()
        provider.addFolder(home, file("b.zip"))
        provider.addFolder(inside, file("rom.gba", size = 9))
        provider.putFile(inside.child("rom.gba"), "123456789".toByteArray())
        show()
        row("b.zip").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_A)

        openDetails("rom.gba")
        compose.onNodeWithText("Calculate").performScrollTo().performClick()
        settle()

        compose.onNodeWithText("cbf43926").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `a date that cannot be is left out`() {
        provider.addFolder(home, Entry("odd.bin", Entry.Kind.File, size = 1, modified = Instant.MAX))
        show()
        openDetails("odd.bin")

        compose.onNode(hasText("1 B") and hasText("Size")).assertIsDisplayed()
        compose.onNodeWithText("Changed").assertDoesNotExist()
    }

    @Test
    fun `closing the sheet stops the count`() {
        show()
        val stall = provider.stallNext(FsCall.List)
        openDetails("ROMs")
        assertEquals(false, details?.total?.complete)

        compose.onNodeWithText("Close").performClick()
        stall.release()
        settle()

        assertNull(details)
        compose.onNodeWithText("Contains").assertDoesNotExist()
    }

    @Test
    fun `closing the sheet stops the read, and it can start again`() {
        show()
        openDetails("photo.jpg")
        val stall = provider.stallNext(FsCall.OpenRead)
        compose.onNodeWithText("Calculate").performScrollTo().performClick()
        settle()
        compose.onNodeWithText("Stop").performScrollTo().assertIsDisplayed()

        compose.onNodeWithText("Close").performClick()
        stall.release()
        settle()
        assertNull(details)

        openDetails("photo.jpg")
        assertNull(details?.checksums)
    }

    @Test
    fun `a stopped read offers to calculate again`() {
        show()
        openDetails("photo.jpg")
        provider.stallNext(FsCall.OpenRead)
        compose.onNodeWithText("Calculate").performScrollTo().performClick()
        settle()
        assertEquals(ChecksumProgress.Reading(read = 0, total = 9), details?.checksums)

        compose.onNodeWithText("Stop").performScrollTo().performClick()
        settle()

        compose.onNodeWithText("Calculate").assertIsDisplayed()
        assertNull(details?.checksums)
    }
}
