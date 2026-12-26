package io.github.ctorres345.hemisphere.core.fs

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.content.res.AssetFileDescriptor
import android.content.res.AssetFileDescriptor.UNKNOWN_LENGTH
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.ReceivedFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.CountDownLatch

/** Files that another app sends, through the real `ContentResolver`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReceivedFilesTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val received = ResolverReceivedFiles(app, Dispatchers.Unconfined)

    @Before
    fun installApps() {
        install("com.other.app", "other")
        install(app.packageName, "own")
        SenderProvider.reset()
    }

    private fun install(
        packageName: String,
        authority: String,
    ) {
        val info =
            ProviderInfo().also {
                it.name = "$packageName.Sender"
                it.packageName = packageName
                it.authority = authority
            }
        shadowOf(app.packageManager).addOrUpdateProvider(info)
        Robolectric.buildContentProvider(SenderProvider::class.java).create(info)
    }

    @Test
    fun `a file has the name and size its app says, and its bytes`() =
        runTest {
            SenderProvider.row = listOf("photo.jpg", 5L)

            val uri = "content://other/1"
            assertEquals(FsResult.Ok(ReceivedFile(uri, "photo.jpg", 5)), received.describe(uri))
            assertEquals("bytes", (received.open(uri) as FsResult.Ok).value.use { it.reader().readText() })
        }

    @Test
    fun `a file that is a part of a larger one is that part, each time`() =
        runTest {
            SenderProvider.part = 1L to 3L

            repeat(2) {
                val opened = received.open("content://other/1") as FsResult.Ok
                assertEquals("yte", opened.value.use { it.reader().readText() })
            }
        }

    @Test
    fun `a part that starts before the file is an error, and what was opened is closed`() =
        runTest {
            SenderProvider.part = -2L to 3L

            val refused = FsResult.Err(FsError.Io("starts before its first byte"))
            assertEquals(refused, received.open("content://other/1"))
            assertEquals(false, SenderProvider.opened?.fileDescriptor?.valid())
        }

    @Test
    fun `without a name the end of the URI is used, with the ending of its type, and no size is not zero bytes`() =
        runTest {
            shadowOf(MimeTypeMap.getSingleton()).addExtensionMimeTypeMapping("png", "image/png")
            val uri = "content://other/files/a%2F42"
            val expected = FsResult.Ok(ReceivedFile(uri, "42.png", null))

            listOf(null, listOf(null, null), listOf(" ", 0L), listOf(null, -1L)).forEach { row ->
                SenderProvider.row = row
                assertEquals(expected, received.describe(uri))
            }
        }

    @Test
    fun `only a content URI of another app is read`() =
        runTest {
            SenderProvider.row = listOf("a", 1L)
            val refused =
                listOf(
                    "file:///data/data/a",
                    "content://own/a",
                    "content://0@own/a",
                    "https://other/a",
                    "content:a",
                    "a",
                    "",
                )

            refused.forEach { uri ->
                assertEquals(uri, FsResult.Err(FsError.Unsupported), received.describe(uri))
                assertEquals(uri, FsResult.Err(FsError.Unsupported), received.open(uri))
            }
            assertEquals(0, SenderProvider.calls)
        }

    @Test
    fun `an app that does not let its file be read, or fails, is an error and not a crash`() =
        runTest {
            val uri = "content://other/1"
            mapOf(
                SecurityException("no grant") to FsError.NotLent,
                IllegalStateException("bug") to FsError.Io("bug"),
            ).forEach { (failure, error) ->
                SenderProvider.failure = failure
                assertEquals(FsResult.Err(error), received.describe(uri))
                assertEquals(FsResult.Err(error), received.open(uri))
            }
            SenderProvider.failure = null
            SenderProvider.gone = true
            assertEquals(FsResult.Err(FsError.NotLent), received.open(uri))
        }

    @Test(timeout = 10_000)
    fun `an app that is slow to open its file can be left, and a file that comes late is closed`() =
        runBlocking<Unit> {
            val slow = ResolverReceivedFiles(app, Dispatchers.IO)
            val answer = CountDownLatch(1)
            SenderProvider.opening = answer
            val opening = launch(Dispatchers.Default) { slow.open("content://other/1") }
            withContext(Dispatchers.IO) { SenderProvider.asked.await() }

            opening.cancelAndJoin()

            answer.countDown()
            while (SenderProvider.opened?.fileDescriptor?.valid() != false) delay(10)
        }
}

/** The other app's provider. Static, since Android makes the provider itself. */
class SenderProvider : ContentProvider() {
    override fun onCreate() = true

    override fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?,
    ): Cursor {
        called()
        val cursor = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE))
        row?.let(cursor::addRow)
        return cursor
    }

    override fun openFile(
        uri: Uri,
        mode: String,
    ): ParcelFileDescriptor {
        called()
        if (gone) throw FileNotFoundException("gone")
        asked.countDown()
        opening?.await()
        val file = File.createTempFile("sent", null).apply { writeText("bytes") }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode)).also { opened = it }
    }

    override fun openAssetFile(
        uri: Uri,
        mode: String,
    ): AssetFileDescriptor {
        val (start, length) = part ?: return AssetFileDescriptor(openFile(uri, mode), 0, UNKNOWN_LENGTH)
        return AssetFileDescriptor(openFile(uri, mode), start, length)
    }

    private fun called() {
        calls++
        failure?.let { throw it }
    }

    override fun getType(uri: Uri) = "image/png"

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ): Uri? = null

    override fun delete(
        uri: Uri,
        selection: String?,
        selectionArgs: Array<String>?,
    ) = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<String>?,
    ) = 0

    companion object {
        var row: List<Any?>? = null
        var failure: RuntimeException? = null
        var gone = false

        /** Where the file is in what is opened, and its length. */
        var part: Pair<Long, Long>? = null
        var calls = 0

        /** Holds [openFile], once [asked], until it is counted down. */
        var opening: CountDownLatch? = null
        var asked = CountDownLatch(1)

        @Volatile var opened: ParcelFileDescriptor? = null

        fun reset() {
            row = null
            failure = null
            gone = false
            part = null
            calls = 0
            opening = null
            asked = CountDownLatch(1)
            opened = null
        }
    }
}
