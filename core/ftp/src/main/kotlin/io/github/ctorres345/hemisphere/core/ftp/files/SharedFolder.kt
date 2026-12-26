package io.github.ctorres345.hemisphere.core.ftp.files

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.Source
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.andThen
import java.text.Normalizer

/** A file or folder that is there and may be shown. */
internal data class SharedEntry(
    val path: FsPath,
    val entry: Entry,
) {
    val isFolder: Boolean get() = entry.kind == Entry.Kind.Folder
}

/**
 * The one folder the server shares, [root], and what of it a client may see. A client names a place by its names
 * below [root] only, so there is no way to say one outside it ([SharedPaths]). Everything a client may not see is
 * `NotFound`, so it cannot tell that it is there: the app's own files, links (which can lead anywhere) and what is
 * behind them, and names that would break the lines of a listing.
 */
internal class SharedFolder(
    private val root: FsPath,
    private val volumes: VolumeRepository,
) {
    fun provider(): FsResult<FileSystemProvider> = volumes.providerFor(root.volume)

    suspend fun find(names: List<String>): FsResult<SharedEntry> =
        provider().andThen { provider ->
            pathOf(provider, names).andThen { path ->
                provider.stat(path).andThen { FsResult.Ok(SharedEntry(path, it)) }
            }
        }

    /** The place called [names] below [from], there or not, when none of [names] is hidden from a client. */
    private suspend fun pathOf(
        provider: FileSystemProvider,
        names: List<String>,
        from: FsPath = root,
    ): FsResult<FsPath> {
        var path = from
        for (name in names) {
            val parent = path
            path = parent.child(name)
            val isHidden = !isShown(name) || provider.isLink(path) || provider.isAlias(parent, name)
            if (isHidden) return FsResult.Err(FsError.NotFound)
        }
        return FsResult.Ok(path)
    }

    /**
     * Whether what [name] opens in [folder] is listed there under another name. A file system can take more than one
     * name for an entry (a dot at the end, `TRASH-~1`, letters it ignores), which would open a hidden one.
     */
    private suspend fun FileSystemProvider.isAlias(
        folder: FsPath,
        name: String,
    ): Boolean {
        if (hasOneSpelling(name)) return false
        val names = childNames(folder).orNull().orEmpty()
        val listed = names.find { it == name } ?: names.find { nfc(it).equals(nfc(name), ignoreCase = true) }
        return if (listed != null) !isShown(listed) else stat(folder.child(name)) is FsResult.Ok
    }

    /**
     * Where a client may make a new entry called [names]: its folder is there and may be seen, and the volume and the
     * app take the name.
     */
    suspend fun placeFor(names: List<String>): FsResult<FsPath> {
        val name = names.lastOrNull() ?: return FsResult.Err(FsError.InvalidName)
        return find(names.dropLast(1)).andThen { parent ->
            if (!parent.isFolder) return@andThen FsResult.Err(FsError.NotFound)
            allowed(name).andThen { provider().andThen { pathOf(it, listOf(name), parent.path) } }
        }
    }

    private fun allowed(name: String): FsResult<Unit> =
        volumes.limitsFor(root.volume).andThen { limits ->
            InternalEntries.checkName(name, limits)?.let { FsResult.Err(it) } ?: FsResult.Ok(Unit)
        }

    /** What is in [folder]; the error when it cannot all be read, never a short list. */
    suspend fun list(folder: FsPath): FsResult<List<SharedEntry>> =
        when (val provider = provider()) {
            is FsResult.Ok -> provider.value.shownIn(folder)
            is FsResult.Err -> provider
        }

    private suspend fun FileSystemProvider.shownIn(folder: FsPath): FsResult<List<SharedEntry>> {
        val entries = mutableListOf<SharedEntry>()
        var error: FsError? = null
        list(folder).collect { batch ->
            when (batch) {
                is FsResult.Ok -> batch.value.filter { isShown(it.name) }.mapTo(entries) { it.inside(folder) }
                is FsResult.Err -> error = batch.error
            }
        }
        return error?.let { FsResult.Err(it) } ?: FsResult.Ok(entries.filterNot { isLink(it.path) })
    }

    private fun Entry.inside(folder: FsPath) = SharedEntry(folder.child(name, ref), this)

    suspend fun read(
        file: FsPath,
        offset: Long,
    ): FsResult<Source> =
        when (val provider = provider()) {
            is FsResult.Ok -> provider.value.openRead(file, offset)
            is FsResult.Err -> provider
        }

    private companion object {
        fun isShown(name: String): Boolean = !InternalEntries.isReserved(name) && name.none(Char::isISOControl)

        /** Plain letters stand for themselves on every file system, so most names need no look at the whole folder. */
        fun hasOneSpelling(name: String): Boolean =
            name.all { it in ' '..'}' } && name.last() != '.' && name.last() != ' '

        /** A Mac sends an accent as a letter of its own. */
        fun nfc(name: String): String = Normalizer.normalize(name, Normalizer.Form.NFC)
    }
}

internal fun <T> FsResult<T>.orNull(): T? = (this as? FsResult.Ok)?.value
