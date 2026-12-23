package io.github.ctorres345.hemisphere.core.fs

import android.app.Application
import android.content.pm.ProviderInfo
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.DocumentsContract
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files
import java.util.UUID

/** Files on every kind of volume as URIs, through the real `FileProvider` and the app's real `share_paths.xml`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShareUriProviderTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val internal: File = Environment.getExternalStorageDirectory()
    private val volumes = FakeVolumeRepository()
    private val card = VolumeId("1234-5678")

    // FileProvider keeps its roots per authority for the whole process, and the storage folder is new in each test.
    private val authority = "test-${UUID.randomUUID()}.files"
    private val share = AndroidShareUriProvider(app, volumes, Dispatchers.Unconfined, authority)

    @Before
    fun declareFileProvider() {
        val info =
            ProviderInfo().also {
                it.name = FileProvider::class.java.name
                it.packageName = app.packageName
                it.authority = authority
                it.grantUriPermissions = true
                it.metaData = Bundle().apply { putInt("android.support.FILE_PROVIDER_PATHS", R.xml.share_paths) }
            }
        shadowOf(app.packageManager).addOrUpdateProvider(info)
        Robolectric.buildContentProvider(FileProvider::class.java).create(info)
    }

    private fun mount(
        id: VolumeId,
        provider: FileSystemProvider,
    ): FsPath {
        volumes.mount(Volume(id, "Volume", Volume.Kind.SdCard), provider)
        return FsPath.root(id)
    }

    private fun mountLocal(root: File) =
        mount(PrimaryVolume, LocalProvider(mapOf(PrimaryVolume to root), Dispatchers.Unconfined))

    /** A card whose path the test machine does not have: only its place matters. */
    private fun cardByPath(): FileSystemProvider =
        object : FileSystemProvider by LocalProvider(emptyMap(), Dispatchers.Unconfined), SharesFiles {
            override suspend fun shareSource(path: FsPath) =
                FsResult.Ok(ShareSource.LocalFile(File("/storage/${card.value}/${path.segments.joinToString("/")}")))
        }

    private fun FsResult<Uri>.uri(): Uri = (this as FsResult.Ok).value

    @Test
    fun `a file on internal storage gets a content URI that reads its bytes`() =
        runTest {
            File(internal, "Pictures").mkdirs()
            File(internal, "Pictures/a b.jpg").writeText("photo")
            val root = mountLocal(internal)

            val uri = share.shareableUri(root.child("Pictures").child("a b.jpg")).uri()

            assertEquals("content://$authority/internal/Pictures/a%20b.jpg", uri.toString())
            assertEquals("photo", app.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() })
        }

    @Test
    fun `a file on a card read by path gets a content URI under storage`() =
        runTest {
            val root = mount(card, cardByPath())

            val uri = share.shareableUri(root.child("game.gba")).uri()

            assertEquals("content://$authority/storage/1234-5678/game.gba", uri.toString())
        }

    @Test
    fun `a SAF document is given by its own URI under the grant`() =
        runTest {
            val tree = "content://$EXTERNAL_STORAGE_AUTHORITY/tree/1234-5678%3A"
            val documents = ResolverDocumentStore(app.contentResolver, tree.toUri())
            val store =
                object : DocumentStore by documents {
                    override fun query(id: String) =
                        DocumentRow(id, id.substringAfterLast('/').substringAfter(':'), false)
                }
            val root = mount(card, saf(store))

            val uri = share.shareableUri(root.child("a.pdf")).uri()

            assertEquals(EXTERNAL_STORAGE_AUTHORITY, uri.authority)
            assertEquals("1234-5678:", DocumentsContract.getTreeDocumentId(uri))
            assertEquals("1234-5678:a.pdf", DocumentsContract.getDocumentId(uri))
        }

    private fun saf(store: DocumentStore) =
        SafProvider(card, store, SafRoot("1234-5678:", pathIds = true), VolumeLimits.EXFAT, Dispatchers.Unconfined)

    @Test
    fun `a card on Android 10 gives the document with a grant and the path without one`() =
        runTest {
            val file = File(internal, "a.pdf").apply { writeText("pdf") }
            val paths = LocalProvider(mapOf(card to internal), Dispatchers.Unconfined)
            val store = FakeDocumentStore("card")
            val same = store.create("card", "application/pdf", "a.pdf")
            store.openWrite(same, truncate = true).use { it.write("pdf".toByteArray()) }
            val granted = SafProvider(card, store, SafRoot("card"), VolumeLimits.EXFAT, Dispatchers.Unconfined)

            val root = mount(card, LegacyRemovableProvider(paths, granted))
            assertEquals(store.uri(same), share.shareableUri(root.child("a.pdf")).uri().toString())

            // SAF now sees a file the path does not: hand over the one the user sees.
            file.writeText("another length")
            assertEquals(
                "content://$authority/internal/a.pdf",
                share.shareableUri(root.child("a.pdf")).uri().toString(),
            )

            mount(card, LegacyRemovableProvider(paths, saf = null))
            assertEquals(
                "content://$authority/internal/a.pdf",
                share.shareableUri(root.child("a.pdf")).uri().toString(),
            )
        }

    @Test
    fun `the app's private files are refused, also through a link`() =
        runTest {
            val secret = File(app.filesDir, "user.db").apply { writeText("private") }
            File(app.cacheDir, "c.txt").writeText("private")
            Files.createSymbolicLink(File(internal, "link.txt").toPath(), secret.toPath())

            val refused = FsResult.Err(FsError.AccessDenied)
            assertEquals(refused, share.shareableUri(mountLocal(app.filesDir).child("user.db")))
            assertEquals(refused, share.shareableUri(mountLocal(app.cacheDir).child("c.txt")))
            assertEquals(refused, share.shareableUri(mountLocal(internal).child("link.txt")))
        }

    @Test
    fun `the app's own home folder is refused`() =
        runTest {
            val home = File(app.filesDir, "home").apply { mkdirs() }
            File(home, "Readme.txt").writeText("a")
            val repo =
                appHomeVolumes(app.filesDir, internal, GrantedAccess, Dispatchers.Unconfined)
            val root = mount(AppHomeVolume, (repo.providerFor(AppHomeVolume) as FsResult.Ok).value)

            assertEquals(FsResult.Err(FsError.AccessDenied), share.shareableUri(root.child("Readme.txt")))
        }

    @Test
    fun `a path that climbs out of its volume is refused`() =
        runTest {
            File(internal, "a.txt").writeText("a")
            val root = mountLocal(File(internal, "Music").apply { mkdirs() })

            assertEquals(FsResult.Err(FsError.InvalidName), share.shareableUri(root.child("..").child("a.txt")))
        }

    @Test
    fun `a folder, a missing file and a pulled card give an error`() =
        runTest {
            File(internal, "Music").mkdirs()
            val root = mountLocal(internal)
            val documents = mount(card, saf(FakeDocumentStore("1234-5678:")))

            assertEquals(FsResult.Err(FsError.Unsupported), share.shareableUri(root.child("Music")))
            assertEquals(FsResult.Err(FsError.NotFound), share.shareableUri(root.child("gone.txt")))
            assertEquals(FsResult.Err(FsError.Unsupported), share.shareableUri(documents))
            assertEquals(FsResult.Err(FsError.NotFound), share.shareableUri(documents.child("gone.txt")))
            volumes.unmount(card)
            assertTrue(share.shareableUri(documents.child("a.txt")) == FsResult.Err(FsError.VolumeUnavailable))
        }
}
