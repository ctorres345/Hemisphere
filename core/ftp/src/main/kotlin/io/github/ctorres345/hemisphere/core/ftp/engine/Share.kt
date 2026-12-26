package io.github.ctorres345.hemisphere.core.ftp.engine

import io.github.ctorres345.hemisphere.core.fs.Sink
import io.github.ctorres345.hemisphere.core.fs.Source
import io.github.ctorres345.hemisphere.core.ftp.files.FolderChanges
import io.github.ctorres345.hemisphere.core.ftp.files.Refusal
import io.github.ctorres345.hemisphere.core.ftp.files.SharedEntry
import io.github.ctorres345.hemisphere.core.ftp.files.SharedFolder
import io.github.ctorres345.hemisphere.core.ftp.files.Uploads
import io.github.ctorres345.hemisphere.core.ftp.files.orNull
import io.github.ctorres345.hemisphere.core.model.FsResult
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.time.Instant
import kotlin.coroutines.CoroutineContext

/**
 * The shared folder for FtpServer, which calls it from threads of its own and waits: each call blocks one of them.
 * [context] holds the job of this run of the server, so stopping it ends every call.
 */
internal class Share(
    private val folder: SharedFolder,
    private val changes: FolderChanges,
    private val uploads: Uploads,
    private val context: CoroutineContext,
) {
    val allowsChanges: Boolean get() = changes.areAllowed

    fun find(names: List<String>): SharedEntry? = blocking { folder.find(names).orNull() }

    fun list(place: SharedEntry): List<SharedEntry> = blocking { folder.list(place.path) }.orThrow()

    fun read(
        place: SharedEntry,
        offset: Long,
    ): Source = blocking { folder.read(place.path, offset) }.orThrow()

    fun createFolder(names: List<String>): Boolean = blocking { changes.createFolder(names) } == null

    fun delete(names: List<String>): Boolean = blocking { changes.delete(names) } == null

    fun move(
        from: List<String>,
        to: List<String>,
    ): Boolean = blocking { changes.move(from, to) } == null

    fun setModified(
        names: List<String>,
        modified: Instant,
    ): Boolean = blocking { changes.setModified(names, modified) } == null

    fun receive(
        names: List<String>,
        transfer: (Sink) -> Boolean,
    ): Refusal? = blocking { uploads.receive(changes, names, transfer) }

    private fun <T> blocking(block: suspend () -> T): T = runBlocking(context) { block() }

    private fun <T> FsResult<T>.orThrow(): T =
        when (this) {
            is FsResult.Ok -> value
            is FsResult.Err -> throw IOException("$error")
        }
}
