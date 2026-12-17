package io.github.ctorres345.hemisphere.core.fs

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ctorres345.hemisphere.core.fs.testing.FileSystemProviderContract
import io.github.ctorres345.hemisphere.core.model.Capabilities
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.ProviderRef
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/**
 * The shared contract suite against [SafProvider] on the emulator's virtual SD card, through a real
 * root grant and Android's storage provider. Each test gets a fresh folder on the card as its volume
 * root, deleted afterwards. Set-up: `core/fs/src/androidTest/README.md`.
 */
@RunWith(AndroidJUnit4::class)
@Suppress("InjectDispatcher") // real provider I/O on its own threads
class SafProviderContractTest : FileSystemProviderContract() {
    private val volume = VolumeId("card")
    private val resolver get() = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
    private val store by lazy { ResolverDocumentStore(resolver, tree) }
    private val cardRootId by lazy { TreeRef.parse(tree.toString())!!.documentId }

    /** This test's own folder on the card, the volume root the suite sees. */
    private val testRootId by lazy {
        store.create(cardRootId, DocumentStore.MIME_FOLDER, "hemisphere-test-${UUID.randomUUID()}")
    }

    override fun newProvider(): FileSystemProvider = provider(VolumeLimits.EXFAT)

    private fun provider(limits: VolumeLimits) =
        SafProvider(volume, store, SafRoot(testRootId, pathIds = true), limits, Dispatchers.IO)

    override fun newRoot(): FsPath = FsPath.root(volume, caseInsensitive = true)

    @After
    fun deleteTestFolder() {
        runCatching { store.delete(testRootId) }
    }

    @Test
    fun capabilitiesAreMoveOnly() {
        assertEquals(Capabilities(move = true), provider.capabilities)
    }

    @Test
    fun freeSpaceIsReportedOnTheCard() =
        runTest {
            val free = provider.freeSpace(volume).value()
            assertTrue("free space on the card: $free", free != null && free > 0)
        }

    @Test
    fun namesAreExact() =
        runTest {
            val names = listOf(".nomedia", "README", "a.weird-ext")
            names.forEach { write(root.child(it), it) }
            names.forEach { provider.rename(root.child(it), "$it-2").value() }
            val target = root.at(provider.createDirectory(root.child("new folder")).value())
            names.forEach { provider.move(root.child("$it-2"), target.child(it)).value() }

            assertEquals(listOf("new folder"), names(root))
            assertEquals(names.sorted(), names(target))
            // Android's media scanner writes its folder path into a `.nomedia` file, so only the others
            // still hold what was written.
            names.filter { it != ".nomedia" }.forEach { assertEquals(it, read(target.child(it))) }

            // The storage provider swaps characters FAT refuses (`a:b` becomes `a_b`). With no name
            // rules of our own, that changed name must be undone and reported, leaving nothing.
            val unchecked = provider(VolumeLimits.NONE)
            assertError(FsError.AlreadyExists, unchecked.createDirectory(root.child("a:b")))
            assertError(FsError.AlreadyExists, unchecked.openWrite(root.child("c:d"), WriteMode.Create))
            assertError(FsError.AlreadyExists, unchecked.rename(target.child("README"), "e:f"))
            assertEquals(listOf("new folder"), names(root))
            assertEquals(names.sorted(), names(target))
        }

    @Test
    fun staleRefFallsBackToName() =
        runTest {
            val first = write(root.child("a.txt"), "first")
            val ref = provider.stat(first).value().ref!!
            provider.delete(first).value()
            write(root.child("a.txt"), "second")
            val folder = root.at(provider.createDirectory(root.child("d")).value())
            val folderRef = provider.stat(folder).value().ref!!
            write(folder.child("b.txt"), "inside")
            // Renaming a folder changes the ids of everything in it on Android's storage provider.
            provider.rename(folder, "e").value()

            assertEquals("second", read(root.child("a.txt", ref)))
            assertEquals("inside", read(root.child("e", folderRef).child("b.txt", ProviderRef("$folderRef/b.txt"))))
            assertEquals("second", read(root.child("a.txt", ProviderRef("no-such-id"))))
            // A live document elsewhere: the old `d/b.txt` id now names a new file, not `e/b.txt`.
            write(root.at(provider.createDirectory(root.child("d")).value()).child("b.txt"), "new")
            assertEquals("inside", read(root.child("e").child("b.txt", ProviderRef("$folderRef/b.txt"))))
            assertEquals("second", read(root.child("a.txt", provider.stat(root.child("e")).value().ref)))
        }

    companion object {
        private lateinit var tree: Uri

        @JvmStatic
        @BeforeClass
        fun grantCard() {
            tree = SafTestTree.cardRoot()
        }
    }
}
