package io.github.ctorres345.hemisphere.core.ftp.files

import io.github.ctorres345.hemisphere.core.data.ftp.PendingUpload
import io.github.ctorres345.hemisphere.core.data.ftp.UploadJournal
import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.Sink
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.fs.WriteMode
import io.github.ctorres345.hemisphere.core.fs.fsErrorOf
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.jobs.MountTask
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.KeepBothNames
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.andThen
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Takes uploads so that a cut one leaves no half file: the bytes go to a hidden temp name next to the target, and
 * the file gets its name only once it is complete. A file it replaces keeps its bytes until then, also when the app
 * is killed half-way: each upload is in the [journal] while it runs, and what an earlier run left is put right
 * when its volume mounts.
 */
@Singleton
internal class Uploads
    @Inject
    constructor(
        private val volumes: VolumeRepository,
        private val queue: JobQueue,
        private val journal: UploadJournal,
    ) : MountTask {
        private val running = ConcurrentHashMap.newKeySet<FsPath>()

        /**
         * Writes [names] with [transfer], which returns whether it got all of the file. Returns why there is no
         * new file, or null when it is there.
         */
        suspend fun receive(
            changes: FolderChanges,
            names: List<String>,
            transfer: (Sink) -> Boolean,
        ): Refusal? {
            var cut = false
            val refusal =
                changes.create(names) { provider, target ->
                    provider.isReplacing(target).andThen { replaces ->
                        val temp = target.parent().child(TEMP_PREFIX + UUID.randomUUID())
                        journaled(PendingUpload(temp, target)) { upload ->
                            provider.openWrite(temp, WriteMode.Create).andThen { sink ->
                                cut = !sink.fill(transfer)
                                if (cut) CUT else provider.putInPlace(upload, replaces)
                            }
                        }
                    }
                }
            return if (cut) Refusal.Cut else refusal
        }

        /** Whether [transfer] wrote it all. The sink is closed, and so on the disk, when this returns. */
        private fun Sink.fill(transfer: (Sink) -> Boolean): Boolean = use(transfer)

        /** Whether a file is called [target], which an upload may replace. Anything else there is an error. */
        private suspend fun FileSystemProvider.isReplacing(target: FsPath): FsResult<Boolean> =
            when (val taken = stat(target)) {
                is FsResult.Ok -> {
                    if (taken.value.kind == Entry.Kind.File) FsResult.Ok(true) else FsResult.Err(FsError.AlreadyExists)
                }

                is FsResult.Err -> {
                    if (taken.error == FsError.NotFound) FsResult.Ok(false) else taken
                }
            }

        /** Runs [block] with [upload] in the journal, then puts right what it left, whatever ended it. */
        private suspend fun journaled(
            upload: PendingUpload,
            block: suspend (PendingUpload) -> FsResult<*>,
        ): FsResult<*> {
            running += upload.temp
            try {
                journal.add(upload)
                return block(upload)
            } catch (e: IOException) {
                return FsResult.Err(fsErrorOf(e))
            } finally {
                withContext(NonCancellable) { settleNow(upload) }
                running -= upload.temp
            }
        }

        /** Leaves it in the journal, for the next mount, when it cannot be put right now. */
        private suspend fun settleNow(upload: PendingUpload) {
            val provider = volumes.providerFor(upload.temp.volume).orNull() ?: return
            try {
                provider.settle(upload)
            } catch (
                @Suppress("SwallowedException") e: IOException, // the journal cannot be written
            ) {
                return
            }
        }

        /**
         * [replaces] tells what was there before the transfer, which can take long: a file or folder that another app
         * made under the name since then stays.
         */
        private suspend fun FileSystemProvider.putInPlace(
            upload: PendingUpload,
            replaces: Boolean,
        ): FsResult<*> =
            isReplacing(upload.target)
                .andThen { isThere ->
                    when {
                        !isThere -> FsResult.Ok(Unit)
                        !replaces -> FsResult.Err(FsError.AlreadyExists)
                        else -> rename(upload.target, upload.replaced.name.orEmpty())
                    }
                    // When this fails, settle() gives the old file its name back. It takes no name that is in use.
                }.andThen { rename(upload.temp, upload.target.name.orEmpty()) }
                .andThen { syncFolder(upload.target.parent()) }

        override suspend fun onMount(volume: VolumeId): Boolean {
            val left = journal.pending().filter { it.temp.volume == volume && it.temp !in running }
            val provider = volumes.providerFor(volume).orNull() ?: return left.isEmpty()
            return left
                .map { upload -> queue.withClaim(listOf(upload.target)) { provider.settle(upload) } == true }
                .all { it }
        }

        /** Puts right what [upload] left, wherever it stopped. `false` when that has to be tried again. */
        private suspend fun FileSystemProvider.settle(upload: PendingUpload): Boolean {
            val temp = isThere(upload.temp)
            val old = isThere(upload.replaced)
            val target = isThere(upload.target)
            val isDone =
                temp != null && old != null && target != null &&
                    (!old || settleReplaced(upload, isTempLeft = temp, isTargetThere = target)) &&
                    (!temp || delete(upload.temp) is FsResult.Ok)
            if (isDone) journal.remove(upload)
            return isDone
        }

        /** The file being replaced gets its name back when the new one did not take it, and is deleted when it did. */
        private suspend fun FileSystemProvider.settleReplaced(
            upload: PendingUpload,
            isTempLeft: Boolean,
            isTargetThere: Boolean,
        ): Boolean =
            when {
                !isTargetThere -> rename(upload.replaced, upload.target.name.orEmpty())

                // The new file never took its name, so the one there now is someone else's: keep both.
                isTempLeft -> renameToFreeName(upload)

                else -> delete(upload.replaced)
            } is FsResult.Ok

        private suspend fun FileSystemProvider.renameToFreeName(upload: PendingUpload): FsResult<*> =
            volumes.limitsFor(upload.target.volume).andThen { limits ->
                childNames(upload.target.parent()).andThen { names ->
                    val parent = upload.target.parent()
                    val taken = names.mapTo(mutableSetOf()) { parent.child(it) }
                    val name =
                        KeepBothNames.next(upload.target.name.orEmpty(), Entry.Kind.File, limits) { next ->
                            parent.child(next) in taken
                        }
                    if (name == null) FsResult.Err(FsError.InvalidName) else rename(upload.replaced, name)
                }
            }

        /** Null when it cannot be told now. A pulled card says that nothing is there, so its root is asked too. */
        private suspend fun FileSystemProvider.isThere(path: FsPath): Boolean? =
            when (val found = stat(path)) {
                is FsResult.Ok -> {
                    true
                }

                is FsResult.Err -> {
                    val root = FsPath.root(path.volume, path.caseInsensitive, path.idAddressed)
                    false.takeIf { found.error == FsError.NotFound && stat(root) is FsResult.Ok }
                }
            }

        companion object {
            /** Hidden from listings, and jobs skip it, as they do a copy's temp files. */
            const val TEMP_PREFIX = InternalEntries.COPY_TEMP_PREFIX + "ftp-"
            private val CUT = FsResult.Err(FsError.Io("the upload was cut"))
        }
    }
