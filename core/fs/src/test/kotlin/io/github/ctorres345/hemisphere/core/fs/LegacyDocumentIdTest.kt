package io.github.ctorres345.hemisphere.core.fs

import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [LegacyRemovableProvider] changes files through a [SafProvider] that builds `<uuid>:<path>` ids.
 * A device whose storage provider mints other ids still works, through the name walk from the
 * root, and a built id that names another file is never the one changed.
 */
@Suppress("InjectDispatcher") // the fake store does no real I/O
class LegacyDocumentIdTest {
    private val volume = VolumeId("1234-ABCD")
    private val root = FsPath.root(volume, caseInsensitive = true)
    private val paths = InMemoryProvider(caseInsensitive = true)

    @Test
    fun `ids that are not built from the path fall back to the name walk`() =
        runTest {
            val store = FakeDocumentStore("1234-ABCD:")
            val legacy = LegacyRemovableProvider(paths, pathIdProvider(store))
            val file = root.child("song.mp3")
            onBoth(legacy, file, "la")
            store.calls.clear()

            assertEquals("tune.mp3", (legacy.rename(file, "tune.mp3") as FsResult.Ok).value.name)
            assertTrue("the name walk ran", "children" in store.calls)
            assertEquals(listOf("tune.mp3"), store.children(store.rootId).map { it.name })

            paths.rename(file, "tune.mp3")
            assertEquals(FsResult.Ok(Unit), overwrite(legacy, root.child("tune.mp3"), "longer"))
            assertEquals(listOf("tune.mp3"), store.children(store.rootId).map { it.name })
        }

    @Test
    fun `a built id that names another file is not the one changed`() =
        runTest {
            val store = BuiltIdOfBNamesA(FakeDocumentStore("1234-ABCD:"))
            val legacy = LegacyRemovableProvider(paths, pathIdProvider(store))
            onBoth(legacy, root.child("a.txt"), "aaaa")
            onBoth(legacy, root.child("b.txt"), "b")

            assertEquals(FsResult.Ok(Unit), legacy.delete(root.child("b.txt")))
            assertEquals(listOf("a.txt"), store.children("1234-ABCD:").map { it.name })
            assertEquals(FsResult.Ok(Unit), overwrite(legacy, root.child("a.txt"), "AAAA"))
            assertEquals(listOf("a.txt"), store.children("1234-ABCD:").map { it.name })
        }

    private suspend fun overwrite(
        legacy: LegacyRemovableProvider,
        path: FsPath,
        text: String,
    ): FsResult<Unit> {
        val sink = legacy.openWrite(path, WriteMode.Overwrite)
        if (sink !is FsResult.Ok) return FsResult.Err((sink as FsResult.Err).error)
        sink.value.use { it.write(text.toByteArray()) }
        (paths.openWrite(path, WriteMode.Overwrite) as FsResult.Ok).value.use { it.write(text.toByteArray()) }
        return FsResult.Ok(Unit)
    }

    private suspend fun onBoth(
        legacy: LegacyRemovableProvider,
        path: FsPath,
        text: String,
    ) {
        val sink = legacy.openWrite(path, WriteMode.Create)
        (sink as? FsResult.Ok ?: error("SAF write of ${path.name}: $sink")).value.use { it.write(text.toByteArray()) }
        (paths.openWrite(path, WriteMode.Create) as FsResult.Ok).value.use { it.write(text.toByteArray()) }
        assertEquals(Entry.Kind.File, (legacy.stat(path) as FsResult.Ok).value.kind)
    }

    private fun pathIdProvider(store: DocumentStore) =
        SafProvider(volume, store, SafRoot("1234-ABCD:", pathIds = true), VolumeLimits.EXFAT, Dispatchers.Unconfined)

    private class BuiltIdOfBNamesA(
        private val inner: FakeDocumentStore,
    ) : DocumentStore by inner {
        override fun query(id: String): DocumentRow? =
            if (id == "1234-ABCD:b.txt") inner.children(inner.rootId).first { it.name == "a.txt" } else inner.query(id)
    }
}
