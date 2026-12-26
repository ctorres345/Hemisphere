package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.IoDispatcher
import io.github.ctorres345.hemisphere.core.fs.RandomAccessOpener
import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.model.ArchivePassword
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
        private val passwords: ArchivePasswords,
        @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) {
        /**
         * Opens the archive at [root] on [provider]; [refuses] names as `Archives.open` does.
         *
         * One that is locked opens with the password that [unlock] took for it, or fails with `PasswordNeeded`.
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
            val context = reader ?: currentCoroutineContext()
            val opening = Opening(provider, root, refuses, context)
            val password = passwords.of(root)
            val opened = open(opening, password)
            if (password == null || !opened.isAboutThePassword()) return opened
            // Another archive took its place: what is wrong with that one shows without a password.
            passwords.forget(root, password)
            return open(opening)
        }

        /**
         * Keeps [password] for [open], as long as the app runs, when it opens the archive at [root] on [provider].
         * A wrong one is `PasswordNeeded`, and so is an archive that is locked and also damaged.
         */
        suspend fun unlock(
            provider: FileSystemProvider,
            root: FsPath,
            password: ArchivePassword,
        ): FsResult<Unit> {
            val opened = open(Opening(provider, root, refuses = { false }, currentCoroutineContext()), password)
            if (opened.isAboutThePassword()) return FsResult.Err(FsError.PasswordNeeded)
            return opened.andThen { archive ->
                val isRight =
                    withContext(NonCancellable + ioDispatcher) {
                        try {
                            archive.isPasswordRight()
                        } finally {
                            runCatching { archive.close() }
                        }
                    }
                if (isRight) {
                    passwords.remember(root, password)
                    FsResult.Ok(Unit)
                } else {
                    FsResult.Err(FsError.PasswordNeeded)
                }
            }
        }

        private suspend fun open(
            opening: Opening,
            password: ArchivePassword? = null,
        ): FsResult<Archive> {
            val type = ArchiveType.of(opening.root.name.orEmpty()) ?: return FsResult.Err(FsError.Unsupported)
            var opened: FsResult<Archive>? = null
            var isHandedOver = false
            try {
                return withContext(NonCancellable + ioDispatcher) {
                    openWhole(opening) { openAs(type, opening, password, it) }.also { opened = it }
                }.also { isHandedOver = true }
            } finally {
                // The way back to a caller that was stopped meanwhile loses the archive.
                val lost = opened as? FsResult.Ok
                if (!isHandedOver && lost != null) {
                    withContext(NonCancellable + ioDispatcher) { runCatching { lost.value.close() } }
                }
            }
        }

        private suspend fun openAs(
            type: ArchiveType,
            opening: Opening,
            password: ArchivePassword?,
            parts: List<FsPath>,
        ): FsResult<Archive> =
            openParts(opening.provider, parts, opening.reader).andThen {
                archives.open(
                    type,
                    StoppableSource(it, opening.reader),
                    name = ArchiveType.folderName(opening.root.name.orEmpty()).orEmpty(),
                    password = password,
                    refuses = opening.refuses,
                )
            }

        /** Finds the files that the archive is made of, by trying to open them with [tryParts]. */
        private suspend fun openWhole(
            opening: Opening,
            tryParts: suspend (List<FsPath>) -> FsResult<Archive>,
        ): FsResult<Archive> {
            val root = opening.root
            // By itself first: whole archives can be called `part1` and `part2` too.
            val alone = tryParts(listOf(root))
            if (!alone.isDamaged()) return alone
            return partsOf(opening.provider, root, opening.reader).andThen { parts ->
                val before = parts.takeWhile { it != root }
                val withoutRoot = if (before.isEmpty()) alone else tryParts(before)
                when {
                    // Those are a whole set, so this file is no part of it.
                    withoutRoot is FsResult.Ok -> alone.also { runCatching { withoutRoot.value.close() } }

                    parts.size == 1 || !withoutRoot.isDamaged() -> withoutRoot

                    else -> tryParts(parts)
                }
            }
        }

        private fun FsResult<*>.isAboutThePassword() =
            this is FsResult.Err && (error == FsError.PasswordNeeded || error == FsError.Damaged)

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

/** The archive to open at [root] on [provider], and the coroutine that reads it. */
private class Opening(
    val provider: FileSystemProvider,
    val root: FsPath,
    val refuses: (String) -> Boolean,
    val reader: CoroutineContext,
)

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
