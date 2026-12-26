package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.IoDispatcher
import io.github.ctorres345.hemisphere.core.fs.RandomAccessOpener
import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.model.ArchiveType
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.andThen
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext

/** Opens the archive in a file, with the other files of its set when it comes in parts. */
class ArchiveOpener
    @Inject
    constructor(
        private val archives: Archives,
        private val files: RandomAccessOpener,
        @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) {
        /**
         * Opens the archive at [root] on [provider]; [refuses] names as `Archives.open` does.
         *
         * Opening can take minutes: a packed tar is unpacked once for its list, and storage that cannot seek has the
         * archive copied first. A stop of [reader] ends that, and any later read, at once ([StoppableSource]), as does
         * its end: it is the coroutine that reads the archive, the caller's unless told. Otherwise an opened
         * archive always reaches the caller, who closes it.
         */
        suspend fun open(
            provider: FileSystemProvider,
            root: FsPath,
            refuses: (String) -> Boolean,
            reader: CoroutineContext? = null,
        ): FsResult<Archive> {
            val type = ArchiveType.of(root.name.orEmpty()) ?: return FsResult.Err(FsError.Unsupported)
            val context = reader ?: currentCoroutineContext()
            var opened: FsResult<Archive>? = null
            var isHandedOver = false
            try {
                return withContext(NonCancellable + ioDispatcher) {
                    openWhole(type, provider, root, refuses, context).also { opened = it }
                }.also { isHandedOver = true }
            } finally {
                // The way back to a caller that was stopped meanwhile loses the archive.
                val lost = opened as? FsResult.Ok
                if (!isHandedOver && lost != null) {
                    withContext(NonCancellable + ioDispatcher) { runCatching { lost.value.close() } }
                }
            }
        }

        private suspend fun openWhole(
            type: ArchiveType,
            provider: FileSystemProvider,
            root: FsPath,
            refuses: (String) -> Boolean,
            context: CoroutineContext,
        ): FsResult<Archive> {
            suspend fun openAs(parts: List<FsPath>) =
                openParts(provider, parts, context).andThen {
                    archives.open(
                        type,
                        StoppableSource(it, context),
                        name = ArchiveType.folderName(root.name.orEmpty()).orEmpty(),
                        refuses = refuses,
                    )
                }
            // By itself first: whole archives can be called `part1` and `part2` too.
            val alone = openAs(listOf(root))
            if (!alone.isDamaged()) return alone
            return partsOf(provider, root, context).andThen { parts ->
                val before = parts.takeWhile { it != root }
                val withoutRoot = if (before.isEmpty()) alone else openAs(before)
                when {
                    // Those are a whole set, so this file is no part of it.
                    withoutRoot is FsResult.Ok -> alone.also { runCatching { withoutRoot.value.close() } }

                    parts.size == 1 || !withoutRoot.isDamaged() -> withoutRoot

                    else -> openAs(parts)
                }
            }
        }

        private fun FsResult<*>.isDamaged() = this is FsResult.Err && error == FsError.Damaged

        private suspend fun openParts(
            provider: FileSystemProvider,
            parts: List<FsPath>,
            context: CoroutineContext,
        ): FsResult<SeekableSource> {
            val opened = mutableListOf<SeekableSource>()
            var areAllOpen = false
            try {
                for (part in parts) {
                    when (val source = files.open(provider, part, ensureActive = context::ensureActive)) {
                        is FsResult.Ok -> opened += source.value
                        is FsResult.Err -> return source
                    }
                }
                return FsResult.Ok(joined(opened)).also { areAllOpen = true }
            } finally {
                // Also when the job is stopped.
                if (!areAllOpen) opened.forEach { runCatching { it.close() } }
            }
        }

        /** The archive at [root] and the other files of the same folder that are parts of it, by their names. */
        private suspend fun partsOf(
            provider: FileSystemProvider,
            root: FsPath,
            context: CoroutineContext,
        ): FsResult<List<FsPath>> {
            val name = root.name.orEmpty()
            if (!ArchiveType.mayHaveParts(name)) return FsResult.Ok(listOf(root))
            val beside = mutableMapOf<String, Entry>()
            var failure: FsResult.Err? = null
            provider.list(root.parent()).collect { batch ->
                context.ensureActive()
                when (batch) {
                    is FsResult.Ok -> {
                        batch.value.filter { it.kind == Entry.Kind.File }.associateByTo(
                            beside,
                        ) { it.name }
                    }

                    is FsResult.Err -> {
                        failure = batch
                    }
                }
            }
            return failure ?: FsResult.Ok(
                ArchiveType.partsOf(name, beside.keys).map { part ->
                    if (part == name) root else root.parent().child(part, beside.getValue(part).ref)
                },
            )
        }
    }

/**
 * [source], whose reads end with a `CancellationException` once [context] is stopped. One read of an
 * extracted file can go through much of the archive, which no check between the reads would end.
 */
private class StoppableSource(
    private val source: SeekableSource,
    private val context: CoroutineContext,
) : SeekableSource by source {
    override fun read(into: ByteBuffer): Int {
        context.ensureActive()
        return source.read(into)
    }

    override fun size(): Long {
        context.ensureActive()
        return source.size()
    }
}
