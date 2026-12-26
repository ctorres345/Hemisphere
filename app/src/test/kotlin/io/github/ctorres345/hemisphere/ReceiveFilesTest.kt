package io.github.ctorres345.hemisphere

import android.Manifest.permission.READ_EXTERNAL_STORAGE
import android.Manifest.permission.WRITE_EXTERNAL_STORAGE
import android.app.Application
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import io.github.ctorres345.hemisphere.core.model.ReceivedFile
import io.github.ctorres345.hemisphere.feature.browser.receive.ReceivedEnd
import io.github.ctorres345.hemisphere.jobs.IdleApplication
import io.github.ctorres345.hemisphere.jobs.JobService
import io.github.ctorres345.hemisphere.jobs.JobServiceReceivedAccess
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment

/** What arrives through another app's share sheet, up to the Browser (HEM-138). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = IdleApplication::class)
class ReceiveFilesTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<IdleApplication>()
    private val one = "content://a/1"
    private val two = "content://a/2"

    private fun send(vararg uris: String) =
        Intent(Intent.ACTION_SEND_MULTIPLE)
            .setType("image/*")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris.mapTo(ArrayList()) { it.toUri() })

    private fun sendOne(uri: String) =
        Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, uri.toUri())

    @Test
    fun `Android offers the app for one and for many files of any type`() {
        listOf(sendOne(one), send(one, two)).forEach { intent ->
            val found = app.packageManager.queryIntentActivities(intent.setPackage(app.packageName), 0)
            assertEquals(listOf(MainActivity::class.java.name), found.map { it.activityInfo.name })
        }
    }

    @Test
    fun `one and many files are read from the intent, or from its clip data`() {
        assertEquals(listOf(one), SendRequest.urisOf(sendOne(one)))
        assertEquals(listOf(one, two), SendRequest.urisOf(send(one, two)))

        val clip = ClipData(null, arrayOf("image/jpeg"), ClipData.Item(one.toUri()))
        clip.addItem(ClipData.Item("no file"))
        assertEquals(listOf(one), SendRequest.urisOf(Intent(Intent.ACTION_SEND).apply { clipData = clip }))
    }

    @Test
    fun `text has no files, and extras of another type do not crash the app`() {
        val text = Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, "https://example.org")
        val wrong = Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, "a string")
        val mixed = send().putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(Bundle(), one.toUri()))

        assertEquals(emptyList<String>(), SendRequest.urisOf(text))
        text.clipData = ClipData(null, arrayOf("image/png"), ClipData.Item(two.toUri()))
        assertEquals("the picture of a link", emptyList<String>(), SendRequest.urisOf(text))
        assertEquals(emptyList<String>(), SendRequest.urisOf(wrong))
        assertEquals(listOf(one), SendRequest.urisOf(mixed))
    }

    @Test
    fun `another intent sends nothing, nor does one that Recents repeats`() {
        assertNull(SendRequest.urisOf(Intent(Intent.ACTION_MAIN)))
        assertNull(SendRequest.urisOf(sendOne(one).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)))
    }

    @Test
    fun `the job service gets the right to read every file, for reading only`() {
        JobServiceReceivedAccess(app).keepFor(listOf(ReceivedFile(one, "a"), ReceivedFile(two, "b")))

        val start = shadowOf(app).nextStartedService
        assertEquals(ComponentName(app as Context, JobService::class.java), start.component)
        val clip = checkNotNull(start.clipData)
        assertEquals(listOf<Uri>(one.toUri(), two.toUri()), (0 until clip.itemCount).map { clip.getItemAt(it).uri })
        assertTrue(start.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals(0, start.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    }

    @Test
    fun `files that were sent wait until they are saved or dropped, and only dropping them closes the screen`() {
        var closed = 0
        val inbox = Inbox { closed++ }

        assertTrue(inbox.take(sendOne(one)))
        assertFalse(inbox.take(Intent(Intent.ACTION_MAIN)))
        assertEquals(listOf(one), inbox.sent?.uris)
        inbox.sent?.onEnd?.invoke(ReceivedEnd.Done)
        assertNull(inbox.sent)
        assertEquals(0, closed)

        inbox.take(sendOne(one))
        inbox.sent?.onEnd?.invoke(ReceivedEnd.Cancelled)
        assertEquals(1, closed)
    }

    /** On Android 10, since Robolectric cannot give the access to all files that later versions ask for. */
    @Test
    @Config(sdk = [29])
    fun `sent files reach the Browser, survive a new Activity, and are not offered again once saved`() {
        shadowOf(app as Application).grantPermissions(READ_EXTERNAL_STORAGE, WRITE_EXTERNAL_STORAGE)
        ShadowEnvironment.addExternalDir(app.filesDir.path)
        val controller = Robolectric.buildActivity(MainActivity::class.java, send(one, two)).setup()
        compose.onNodeWithText("2 files to save").assertExists()

        controller.recreate()
        compose.onNodeWithText("2 files to save").assertExists()

        controller.newIntent(sendOne(two))
        compose.onNodeWithText("1 file to save").assertExists()

        checkNotNull(controller.get().inbox.sent).onEnd(ReceivedEnd.Done)
        controller.recreate()
        assertNull(controller.get().inbox.sent)
    }

    /** Android reads all extras at once before 13, and each on its own since. */
    @Test
    @Config(sdk = [29, 34])
    fun `an extra that cannot be read does not crash the app, and the files still come`() {
        ShadowEnvironment.addExternalDir(app.filesDir.path)
        val intent = sendOne(one).putExtra("theirs", Broken())
        intent.clipData = ClipData(null, arrayOf("image/jpeg"), ClipData.Item(one.toUri()))

        val activity = Robolectric.buildActivity(MainActivity::class.java, intent.throughAndroid()).setup().get()

        compose.waitForIdle()
        assertEquals(listOf(one), activity.inbox.sent?.uris)
    }

    /** As it comes from another process: the extras are only bytes until they are read. */
    private fun Intent.throughAndroid(): Intent {
        val parcel = Parcel.obtain()
        writeToParcel(parcel, 0)
        parcel.setDataPosition(0)
        return Intent.CREATOR.createFromParcel(parcel).also { parcel.recycle() }
    }

    private class Broken : Parcelable {
        override fun describeContents() = 0

        override fun writeToParcel(
            dest: Parcel,
            flags: Int,
        ) = Unit

        companion object {
            @JvmField
            val CREATOR =
                object : Parcelable.Creator<Broken> {
                    override fun createFromParcel(source: Parcel): Broken = error("no such class")

                    override fun newArray(size: Int) = arrayOfNulls<Broken>(size)
                }
        }
    }
}
