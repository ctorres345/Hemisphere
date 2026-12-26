package io.github.ctorres345.hemisphere.feature.browser.share

import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.platform.ShareUriProvider
import io.github.ctorres345.hemisphere.feature.browser.BrowserExits
import io.github.ctorres345.hemisphere.feature.browser.BrowserRoute
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModel
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModelFixture
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import io.github.ctorres345.hemisphere.feature.browser.selection.rowActions
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Share opens Android's share sheet with the chosen files, for reading only, or says why it did not (HEM-137). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-port-420dpi")
class ShareFilesTest : BrowserViewModelFixture() {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var viewModel: BrowserViewModel
    private val problems = mutableMapOf<String, FsError>()
    private var ready = CompletableDeferred(Unit)
    private val asked = mutableListOf<FsPath>()

    private val shareUris =
        object : ShareUriProvider {
            override suspend fun shareableUri(path: FsPath): FsResult<Uri> {
                asked += path
                ready.await()
                return problems[path.name]?.let { FsResult.Err(it) } ?: FsResult.Ok(uri(path.name!!))
            }
        }

    @Before
    fun fillHome() {
        val types = shadowOf(MimeTypeMap.getSingleton())
        types.addExtensionMimeTypeMapping("jpg", "image/jpeg")
        types.addExtensionMimeTypeMapping("png", "image/png")
        types.addExtensionMimeTypeMapping("pdf", "application/pdf")
        fill("a.jpg", "b.jpg", "c.png", "d.pdf", "e.rom")
    }

    private fun fill(vararg names: String) =
        provider.addFolder(home, folder("Music"), *names.map { file(it, size = 1) }.toTypedArray())

    private fun uri(name: String): Uri = "content://files/internal/$name".toUri()

    private fun show() {
        viewModel = viewModel()
        compose.setContent { HemisphereTheme { BrowserRoute(viewModel, shareUris, exits = BrowserExits()) } }
        compose.waitForIdle()
    }

    private fun select(vararg names: String) =
        names.forEach { name ->
            viewModel.send(PaneIntent.Mark(row(name), from = home))
            compose.waitForIdle()
        }

    private fun row(name: String): Entry =
        viewModel.tab.listing.entries
            .first { it.name == name }

    private val shareButton get() = compose.onNode(hasText("Share") and hasClickAction())

    private fun share(vararg names: String) {
        select(*names)
        shareButton.performClick()
        compose.waitForIdle()
    }

    private fun started(): Intent? = shadowOf(compose.activity).nextStartedActivity

    private fun assertSheet(
        action: String,
        type: String,
        vararg names: String,
    ) {
        val sheet = started()!!
        assertEquals(Intent.ACTION_CHOOSER, sheet.action)
        val send = IntentCompat.getParcelableExtra(sheet, Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(action, send.action)
        assertEquals(type, send.type)
        val uris = names.map(::uri)
        val streams =
            if (action == Intent.ACTION_SEND) {
                listOf(IntentCompat.getParcelableExtra(send, Intent.EXTRA_STREAM, Uri::class.java))
            } else {
                IntentCompat.getParcelableArrayListExtra(send, Intent.EXTRA_STREAM, Uri::class.java)
            }
        assertEquals(uris, streams)
        assertGrantsReadOnly(send, uris)
        assertGrantsReadOnly(sheet, uris)
        assertNull("opened twice", started())
    }

    private fun assertGrantsReadOnly(
        intent: Intent,
        uris: List<Uri>,
    ) {
        val clip = intent.clipData!!
        assertEquals(uris, List(clip.itemCount) { clip.getItemAt(it).uri })
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, intent.flags)
    }

    @Test
    fun `one file goes to the share sheet with its type, and leaves the selection`() {
        show()

        share("d.pdf")

        assertEquals(listOf(home.child("d.pdf")), asked)
        assertSheet(Intent.ACTION_SEND, "application/pdf", "d.pdf")
        assertTrue(viewModel.tab.selection.isEmpty())
    }

    @Test
    fun `files of one type go together with that type`() {
        show()

        share("a.jpg", "b.jpg")

        assertSheet(Intent.ACTION_SEND_MULTIPLE, "image/jpeg", "a.jpg", "b.jpg")
    }

    @Test
    fun `different images go as images, and other mixes as any type`() {
        show()

        share("a.jpg", "c.png")
        assertSheet(Intent.ACTION_SEND_MULTIPLE, "image/*", "a.jpg", "c.png")

        share("a.jpg", "d.pdf")
        assertSheet(Intent.ACTION_SEND_MULTIPLE, "*/*", "a.jpg", "d.pdf")

        share("a.jpg", "e.rom")
        assertSheet(Intent.ACTION_SEND_MULTIPLE, "*/*", "a.jpg", "e.rom")
    }

    @Test
    fun `a row's menu shares that file alone`() {
        show()
        select("b.jpg")

        viewModel.send(PaneIntent.Act(SelectionAction.Share, from = home, entry = row("a.jpg")))
        compose.waitForIdle()

        assertSheet(Intent.ACTION_SEND, "image/jpeg", "a.jpg")
        assertEquals(1, viewModel.tab.selection.size)
    }

    @Test
    fun `a folder cannot be shared`() {
        show()
        assertTrue(SelectionAction.Share in row("a.jpg").rowActions(found = false))
        assertFalse(SelectionAction.Share in row("Music").rowActions(found = false))

        select("a.jpg", "Music")
        shareButton.assertIsNotEnabled()

        viewModel.send(PaneIntent.Act(SelectionAction.Share, from = home))
        compose.waitForIdle()
        assertNull(started())
    }

    @Test
    fun `with a file gone nothing is sent, and the message says so`() {
        problems["b.jpg"] = FsError.NotFound
        show()

        share("a.jpg", "b.jpg", "c.png")

        compose.onNodeWithText("Some of these files no longer exist. Nothing was shared.").assertIsDisplayed()
        assertNull(started())
        assertEquals(3, viewModel.tab.selection.size)
    }

    @Test
    fun `one file that is gone says so`() {
        problems["a.jpg"] = FsError.NotFound
        show()

        share("a.jpg")

        compose.onNodeWithText("This file no longer exists.").assertIsDisplayed()
        assertNull(started())
    }

    @Test
    fun `files too many for Android say so before they are looked up`() {
        shareMany(count = 1_001, name = { "$it.jpg" })

        assertEquals(emptyList<FsPath>(), asked)
    }

    @Test
    fun `files whose addresses are too long for Android say so`() {
        shareMany(count = 1_000, name = { "$it".padEnd(200, 'x') + ".jpg" })

        assertEquals(1_000, asked.size)
    }

    private fun shareMany(
        count: Int,
        name: (Int) -> String,
    ) {
        fill(*Array(count, name))
        show()
        viewModel.send(PaneIntent.SelectAll)
        viewModel.send(PaneIntent.Mark(row("Music"), from = home))
        compose.waitForIdle()

        shareButton.performClick()
        compose.waitForIdle()

        compose.onNodeWithText("That is too many files to share at once. Select fewer.").assertIsDisplayed()
        assertNull(started())
    }

    @Test
    fun `a hundred files are not too many`() {
        fill(*Array(100) { "$it.jpg" })
        show()
        viewModel.send(PaneIntent.SelectAll)
        viewModel.send(PaneIntent.Mark(row("Music"), from = home))
        compose.waitForIdle()

        shareButton.performClick()
        compose.waitForIdle()

        assertEquals(Intent.ACTION_CHOOSER, started()?.action)
    }

    @Test
    fun `files found after the user left the app are shared when they come back`() {
        ready = CompletableDeferred()
        show()
        share("a.jpg")

        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        ready.complete(Unit)
        compose.waitForIdle()
        assertNull(started())

        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        assertSheet(Intent.ACTION_SEND, "image/jpeg", "a.jpg")
    }

    @Test
    fun `leaving the folder first shares nothing`() {
        ready = CompletableDeferred()
        show()
        viewModel.send(PaneIntent.Act(SelectionAction.Share, from = home, entry = row("a.jpg")))
        compose.waitForIdle()
        assertEquals(1, asked.size)

        viewModel.open("Music")
        compose.waitForIdle()
        ready.complete(Unit)
        compose.waitForIdle()

        assertNull(viewModel.state.value.sharing)
        assertNull(started())
    }

    @Test
    fun `clearing the selection first shares nothing`() {
        ready = CompletableDeferred()
        show()
        share("a.jpg")

        viewModel.send(PaneIntent.ClearSelection)
        compose.waitForIdle()
        ready.complete(Unit)
        compose.waitForIdle()

        assertNull(started())
    }

    @Test
    @Config(qualifiers = "w360dp-h740dp-port-420dpi")
    fun `on a narrow phone Share is under More`() {
        show()
        select("a.jpg")
        shareButton.assertDoesNotExist()

        compose.onNodeWithText("More").performClick()
        shareButton.performClick()
        compose.waitForIdle()

        assertSheet(Intent.ACTION_SEND, "image/jpeg", "a.jpg")
    }
}
