package io.github.ctorres345.hemisphere.core.fs

import io.github.ctorres345.hemisphere.core.fs.testing.FileSystemProviderContract
import io.github.ctorres345.hemisphere.core.model.Capabilities
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.ProviderRef
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.FileNotFoundException

/**
 * The shared contract suite and the SAF rules against [SafProvider] on a [FakeDocumentStore], on the
 * JVM. The instrumented `SafProviderContractTest` runs the same suite on a real SD card tree.
 */
@Suppress("InjectDispatcher") // the fake store does no real I/O
class SafProviderTest : FileSystemProviderContract() {
    private val volume = VolumeId("card")
    private val store = FakeDocumentStore()
    private var denied = 0

    override fun newProvider(): FileSystemProvider =
        SafProvider(
            volume = volume,
            store = store,
            root = SafRoot(store.rootId, move = true),
            limits = VolumeLimits.EXFAT,
            ioDispatcher = Dispatchers.Unconfined,
            onAccessDenied = { denied++ },
        )

    override fun newRoot(): FsPath = FsPath.root(volume, caseInsensitive = true)

    @Test
    fun `capabilities are move only`() {
        assertEquals(Capabilities(move = true, randomAccess = true), provider.capabilities)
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
            names.forEach { assertEquals(it, read(target.child(it))) }
        }

    @Test
    fun `a name the provider changes on create is undone and is AlreadyExists`() =
        runTest {
            store.renames = { "$it.txt" }

            assertError(FsError.AlreadyExists, provider.createDirectory(root.child("docs")))
            assertError(FsError.AlreadyExists, provider.openWrite(root.child("README"), WriteMode.Create))

            assertEquals(emptyList<String>(), store.allNames())
        }

    @Test
    fun `a name the provider changes on rename is put back and is AlreadyExists`() =
        runTest {
            val path = write(root.child("a"), "x")
            store.renames = { if (it == "b") "b (1)" else it }

            assertError(FsError.AlreadyExists, provider.rename(path, "b"))

            assertEquals(listOf("a"), store.allNames())
            assertEquals("x", read(root.child("a")))
        }

    @Test
    fun `a move whose rename step is changed goes back to where it was`() =
        runTest {
            write(root.child("a"), "x")
            provider.createDirectory(root.child("target")).value()
            store.renames = { if (it == "b") "b (1)" else it }

            assertError(FsError.AlreadyExists, provider.move(root.child("a"), root.child("target").child("b")))

            assertEquals(listOf("a", "target"), store.allNames())
        }

    @Test
    fun `an undo that fails is Io and leaves the entry under the name it got`() =
        runTest {
            write(root.child("a"), "x")
            store.renames = { if (it == "c") "c (1)" else it }
            val failing =
                SafProvider(
                    volume,
                    FailingUndoStore(store),
                    SafRoot(store.rootId, move = true),
                    VolumeLimits.EXFAT,
                    Dispatchers.Unconfined,
                )

            val result = failing.rename(root.child("a"), "c")

            assertTrue("expected Io, got $result", (result as FsResult.Err).error is FsError.Io)
            assertEquals(listOf("c (1)"), store.allNames())
        }

    @Test
    fun `a case-only rename whose second step throws puts the name back`() =
        runTest {
            write(root.child("a.txt"), "x")
            store.throwOnRename = 2

            assertTrue(provider.rename(root.child("a.txt"), "A.txt") is FsResult.Err)
            assertEquals(listOf("a.txt"), store.allNames())
        }

    @Test
    fun `a case-only rename does not trust a lookup that still finds the old entry`() =
        runTest {
            write(root.child("a.txt"), "x")

            assertEquals("A.txt", cardProvider(PathTree(store)).rename(root.child("a.txt"), "A.txt").value().name)
            assertEquals(listOf("A.txt"), store.allNames())
        }

    @Test
    fun `the second step of the rename job does not trust a remembered lookup either`() =
        runTest {
            write(root.child("a.txt"), "x")
            val saf = cardProvider(PathTree(store))
            saf.stat(root.child("A.txt")).value()

            saf.rename(root.child("a.txt"), ".hemisphere-rename-7").value()
            assertEquals("A.txt", saf.rename(root.child(".hemisphere-rename-7"), "A.txt").value().name)
        }

    @Test
    fun `a case-only rename onto another entry is AlreadyExists and changes neither`() =
        runTest {
            write(root.child("a.txt"), "x")

            for (pathIds in listOf(true, false)) {
                val saf = cardProvider(PathTree(store, twin = "A.txt"), pathIds)
                assertError(FsError.AlreadyExists, saf.rename(root.child("a.txt"), "A.txt"))
            }
            assertEquals(listOf("a.txt"), store.allNames())
            assertTrue("rename" !in store.calls)
        }

    @Test
    fun `a rename that Android 9 made and then failed on counts as made`() =
        runTest {
            write(root.child("a.txt"), "x")
            val saf = cardProvider(PathTree(store, throwsOnceRenamed = true))

            assertEquals("b.txt", saf.rename(root.child("a.txt"), "b.txt").value().name)
            assertEquals("B.txt", saf.rename(root.child("b.txt"), "B.txt").value().name)
            assertEquals(listOf("B.txt"), store.allNames())

            assertError(FsError.NotFound, saf.rename(root.child("gone.txt"), "c.txt"))
        }

    private fun cardProvider(
        documents: DocumentStore,
        pathIds: Boolean = true,
    ) = SafProvider(
        volume,
        documents,
        SafRoot(store.rootId, pathIds = pathIds),
        VolumeLimits.EXFAT,
        Dispatchers.Unconfined,
    )

    @Test
    fun `a move whose move step throws after the rename puts the name back`() =
        runTest {
            write(root.child("a"), "moving")
            val target = root.at(provider.createDirectory(root.child("target")).value())
            write(target.child("a"), "staying")
            store.throwOnMove = true

            assertTrue(provider.move(root.child("a"), target.child("b")) is FsResult.Err)
            assertEquals(listOf("a", "target"), names(root))
            assertEquals(listOf("a"), names(target))
            assertEquals("moving", read(root.child("a")))
        }

    @Test
    fun `a document served as a stream has no random access`() =
        runTest {
            val file = write(root.child("a"), "x")
            store.canSeek = false

            assertError(FsError.Unsupported, provider.openRandomAccess(file))
        }

    @Test
    fun `a provider not known to move documents has no move`() =
        runTest {
            val plain = SafProvider(volume, store, SafRoot(store.rootId), VolumeLimits.EXFAT, Dispatchers.Unconfined)
            write(root.child("a"), "x")

            assertEquals(Capabilities(randomAccess = true), plain.capabilities)
            assertError(FsError.Unsupported, plain.move(root.child("a"), root.child("b")))
        }

    @Test
    fun `a move into a folder that holds the old name renames first`() =
        runTest {
            write(root.child("a"), "moving")
            val target = root.at(provider.createDirectory(root.child("target")).value())
            write(target.child("a"), "staying")

            val moved = provider.move(root.child("a"), target.child("b")).value()

            assertEquals("b", moved.name)
            assertEquals(listOf("a", "b"), names(target))
            assertEquals("moving", read(target.child("b")))
            assertEquals("staying", read(target.child("a")))
        }

    @Test
    fun staleRefFallsBackToName() =
        runTest {
            val first = write(root.child("a.txt"), "first")
            val ref = provider.stat(first).value().ref!!
            provider.delete(first).value()
            write(root.child("a.txt"), "second")
            write(root.child("other.txt"), "other")
            val otherRef = provider.stat(root.child("other.txt")).value().ref!!

            assertEquals("second", read(root.child("a.txt", ref)))
            // A ref that names a live document with another name is not trusted either.
            assertEquals("second", read(root.child("a.txt", otherRef)))
            assertEquals("second", read(root.child("a.txt", ProviderRef("no-such-id"))))
        }

    @Test
    fun `a revoked grant is AccessDenied and tells the volume list`() =
        runTest {
            write(root.child("a.txt"), "x")
            store.revoked = true

            assertError(FsError.AccessDenied, provider.stat(root.child("a.txt")))
            assertError(FsError.AccessDenied, provider.list(root).first())
            assertEquals(2, denied)
        }

    @Test
    fun `freeSpace is what the provider reports, and null for another volume`() =
        runTest {
            assertEquals(1_000_000L, provider.freeSpace(volume).value())
            assertEquals(null, provider.freeSpace(VolumeId("other")).value())
        }

    @Test
    fun `a negative free size is unknown, not a full volume`() =
        runTest {
            store.free = -1L

            assertEquals(null, provider.freeSpace(volume).value())
        }

    @Test
    fun `the volume root cannot be deleted or renamed`() =
        runTest {
            assertError(FsError.Unsupported, provider.delete(root))
            assertError(FsError.InvalidName, provider.rename(root, "x"))
        }

    @Test
    fun `on path ids the id built from the segments is tried before a walk`() =
        runTest {
            val pathStore = PathIdStore()
            val saf =
                SafProvider(
                    volume,
                    pathStore,
                    SafRoot("card:", pathIds = true),
                    VolumeLimits.EXFAT,
                    Dispatchers.Unconfined,
                )
            pathStore.queried.clear()

            assertEquals("deep", saf.stat(root.child("Music").child("deep")).value().name)
            assertEquals(listOf("card:Music/deep"), pathStore.queried)
        }

    /** A store whose rename back (to a name that was there before) always fails. */
    private class FailingUndoStore(
        private val inner: FakeDocumentStore,
    ) : DocumentStore by inner {
        private var renames = 0

        override fun rename(
            id: String,
            name: String,
        ): String = if (renames++ == 0) inner.rename(id, name) else error("undo refused")
    }

    /**
     * The files right under [inner]'s root with Android-style ids (`root/a.txt`), so a rename changes the id. A
     * lookup folds case, and an id that was found once is found again after its file has moved away, as
     * Android's storage provider does now and then. [twin] is one more file, which only the listing shows. With
     * [throwsOnceRenamed] a rename works and then throws, as on an SD card with Android 9.
     */
    private class PathTree(
        private val inner: FakeDocumentStore,
        private val twin: String? = null,
        private val throwsOnceRenamed: Boolean = false,
    ) : DocumentStore by inner {
        private val found = mutableMapOf<String, DocumentRow>()

        private fun idOf(name: String) = "${inner.rootId}/$name"

        private fun fileAt(id: String) =
            inner.children(inner.rootId).firstOrNull { idOf(it.name).equals(id, ignoreCase = true) }

        override fun query(id: String): DocumentRow? {
            if (id == inner.rootId) return inner.query(id)
            fileAt(id)?.let { found[id] = it.copy(id = id, name = id.substringAfter('/')) }
            return found[id]
        }

        override fun children(id: String): List<DocumentRow> =
            inner.children(id).map { it.copy(id = idOf(it.name)) } +
                listOfNotNull(twin).map { DocumentRow(idOf(it), it, isFolder = false) }

        override fun rename(
            id: String,
            name: String,
        ): String {
            val file = fileAt(id) ?: throw FileNotFoundException(id)
            val renamed = inner.query(inner.rename(file.id, name))!!.name
            if (throwsOnceRenamed) throw FileNotFoundException("Missing file for $id")
            return idOf(renamed)
        }
    }

    /** Android-style ids (`card:Music/deep`), with only the two documents the lookup needs. */
    private class PathIdStore : DocumentStore by FakeDocumentStore("card:") {
        val queried = mutableListOf<String>()

        override fun query(id: String): DocumentRow? {
            queried += id
            return when (id) {
                "card:" -> DocumentRow(id, "", isFolder = true)
                "card:Music/deep" -> DocumentRow(id, "deep", isFolder = true)
                else -> null
            }
        }
    }
}
