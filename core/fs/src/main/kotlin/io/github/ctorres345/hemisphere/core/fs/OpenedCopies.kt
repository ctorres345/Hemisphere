package io.github.ctorres345.hemisphere.core.fs

import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.andThen
import io.github.ctorres345.hemisphere.core.model.encode
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Copies in [folder] of files that no other app can reach, such as those inside an archive, for another app to read.
 * Nothing says when that app is done with one, so they stay until the next start of this app deletes them.
 */
internal class OpenedCopies(
    private val folder: File,
    private val ioDispatcher: CoroutineDispatcher,
    scope: CoroutineScope,
) {
    // One of its own for each run of the app, so that deleting the old ones needs no wait.
    private val ownFolder = folder.resolve(UUID.randomUUID().toString())
    private val lock = Mutex()
    private var places = 0
    private val made = mutableMapOf<Triple<String, Entry, Entry?>, File>()

    init {
        scope.launch(ioDispatcher) {
            folder
                .listFiles()
                .orEmpty()
                .filter { it != ownFolder }
                .forEach { it.deleteRecursively() }
        }
    }

    /**
     * A copy of the file at [path] on [provider], with its name. The one made before when the file is the
     * same, and so is the [archive] it is in: a new version of that can have another file of the same size and date.
     * `InternalStorageFull` when it does not fit. A caller that is cancelled leaves none behind.
     */
    suspend fun copyOf(
        provider: FileSystemProvider,
        path: FsPath,
        archive: Entry? = null,
    ): FsResult<File> =
        withContext(ioDispatcher) {
            lock.withLock {
                provider.stat(path).andThen { entry ->
                    val key = Triple(path.encode(), entry, archive)
                    made[key]?.takeIf { it.isFile }?.let { return@andThen FsResult.Ok(it) }
                    copy(provider, path, entry).also { if (it is FsResult.Ok) made[key] = it.value }
                }
            }
        }

    private suspend fun copy(
        provider: FileSystemProvider,
        path: FsPath,
        entry: Entry,
    ): FsResult<File> {
        // A folder for each, as two files can have one name.
        val place = ownFolder.resolve(places++.toString())
        var isWhole = false
        try {
            place.mkdirs()
            val room = usableBytes(place) ?: Long.MAX_VALUE
            if ((entry.size ?: 0) > room) return FsResult.Err(FsError.InternalStorageFull)
            val copied =
                provider.openRead(path).andThen { source ->
                    catching { source.use { place.resolve(entry.name).also { file -> file.fill(it) } } }
                }
            isWhole = copied is FsResult.Ok
            return copied.orInternalStorageFull()
        } finally {
            if (!isWhole) place.deleteRecursively()
        }
    }

    private suspend fun File.fill(source: Source) {
        val context = currentCoroutineContext()
        outputStream().use { out ->
            source.forEachPart(context::ensureActive) { part, count -> out.write(part, 0, count) }
        }
    }
}
