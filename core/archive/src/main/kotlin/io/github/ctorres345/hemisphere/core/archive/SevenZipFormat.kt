package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.fs.ScratchSpace
import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.model.ArchivePassword
import io.github.ctorres345.hemisphere.core.model.FsError
import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZMethod
import org.apache.commons.compress.archivers.sevenz.SevenZMethodConfiguration
import java.io.IOException
import java.io.InputStream

/**
 * 7z, through Apache Commons Compress and XZ for Java. Most hold many files packed as one ("solid"), so they are read
 * in runs. [heap] is how much memory the app may use at most: the archive says how much unpacking it takes, which can
 * be more than a device has.
 */
internal class SevenZipFormat(
    private val scratch: ScratchSpace,
    private val heap: Long = Runtime.getRuntime().maxMemory(),
    private val maxDictionaries: Long = MAX_DICTIONARIES,
) : ArchiveFormat {
    override fun open(
        source: SeekableSource,
        name: String,
        password: ArchivePassword?,
    ): ArchiveReader {
        val buffered = BufferedSource(source)
        val listLimit = heap / LIST_HEAP_SHARE
        if (sevenZipListSize(buffered, listLimit) > listLimit) throw FsErrorException(FsError.TooMuchMemory)
        // One limit covers both the list and the unpacking, and the list may have far less: try it on its own first.
        val listLimitKiB = (listLimit / KIB).toInt()
        if (password != null) checkSevenZipKeys(buffered) { open(it, listLimitKiB, password) }
        open(buffered, listLimitKiB, password)
        val runs = SevenZipRuns(open(buffered, unpackingLimitKiB(heap), password), source, name, maxDictionaries)
        return RunReader(runs.entries, runs, scratch)
    }

    /** It is never closed: that would only close [source], which the reader does, or the caller when this fails. */
    private fun open(
        source: SeekableSource,
        limitKiB: Int,
        password: ArchivePassword?,
    ): SevenZFile =
        named {
            SevenZFile
                .builder()
                .setSeekableByteChannel(source.apply { position(0) })
                .setMaxMemoryLimitKiB(limitKiB)
                .apply { if (password != null) setPassword(password.text) }
                .get()
        }

    private companion object {
        /** For the list as it is, and as much for what is made of it. */
        const val LIST_HEAP_SHARE = 8
    }
}

/** Commons Compress does not tell which files are packed together, so this goes through all of them once to see. */
private class SevenZipRuns(
    private val archive: SevenZFile,
    private val source: SeekableSource,
    private val name: String,
    maxDictionaries: Long,
) : FileRuns {
    private val packed = LinkedHashMap<ArchiveEntry, SevenZArchiveEntry>()
    private val failures = HashMap<ArchiveEntry, FsErrorException>()
    override val runs = mutableListOf<MutableList<ArchiveEntry>>()
    private val dictionaries: DictionaryBudget
    val entries: List<ArchiveEntry>

    init {
        val files = archive.entries.toList()
        val sums = files.map { file -> file.crcValue.takeIf { file.hasCrc } }
        // CheckedStream compares them. Commons Compress would fail for a good file behind a bad one of the same run.
        files.forEach { it.hasCrc = false }
        val size = files.fold(0L) { sum, file -> sum plusUpToMax file.size }
        if (growsTooMuch(size, source.size())) throw FsErrorException(FsError.Unsafe)
        dictionaries =
            DictionaryBudget(maxOf(maxDictionaries, size.coerceAtMost(Long.MAX_VALUE / PER_BYTE) * PER_BYTE))
        // What the run before starts with: its files share it, and only they.
        var start: SevenZMethodConfiguration? = null
        var failure: FsErrorException? = null
        for ((file, sum) in files.zip(sums)) {
            // A list of many runs that are never read must not go on after a stop.
            source.size()
            val failed = stepTo(file)
            if (!file.hasStream()) {
                packed[entryOf(file, sum, isLocked = false)] = file
                continue
            }
            val methods = file.contentMethods?.toList().orEmpty()
            // Behind a file whose run cannot be unpacked, Commons Compress breaks on the others of the run.
            val isSameFailure = failure != null && failed?.error == FsError.Damaged
            val isNewRun =
                if (methods.isEmpty()) failed != null && !isSameFailure else methods.first() !== start
            if (isNewRun) {
                runs += mutableListOf<ArchiveEntry>()
                start = methods.firstOrNull()
                failure = failed
            }
            val isLocked = failure?.error == FsError.PasswordNeeded || methods.any { it.method == LOCK }
            val entry = entryOf(file, sum, isLocked, isPacked = methods.any { it.method in PACKERS })
            packed[entry] = file
            runs.last() += entry
            failure?.let { failures[entry] = it }
        }
        entries = packed.keys.toList()
        if (runs.isNotEmpty() && runs.all { it.first() in failures } && entries.none { it.isLocked }) {
            throw failures.getValue(runs.first().first())
        }
    }

    /**
     * Steps to [file], the next one in the list. For the first of a run that makes ready to unpack it, but unpacks
     * nothing. Answers why that is not possible.
     */
    private fun stepTo(file: SevenZArchiveEntry): FsErrorException? =
        try {
            readingArchive { named { dictionaries.within { check(archive.nextEntry === file) } } }
            null
        } catch (e: FsErrorException) {
            // Anything else is the storage's failure, not this run's.
            if (e.error in ABOUT_A_RUN && !dictionaries.isSpent) e else throw e
        }

    private fun entryOf(
        file: SevenZArchiveEntry,
        sum: Long?,
        isLocked: Boolean,
        isPacked: Boolean = true,
    ): ArchiveEntry {
        val attributes = if (file.hasWindowsAttributes) file.windowsAttributes else 0
        val unixMode = if (attributes and HAS_UNIX_MODE != 0) attributes ushr UNIX_MODE_AT else 0
        val isSpecial = file.isAntiItem || attributes and WINDOWS_LINK != 0
        return ArchiveEntry(
            path = file.name ?: name,
            kind = if (isSpecial) ArchiveEntry.Kind.Special else kindOf(unixMode, file.isDirectory),
            size = file.size,
            modified = if (file.hasLastModifiedDate) file.lastModifiedTime?.toInstant() else null,
            crc = sum,
            isLocked = isLocked,
            isPacked = isPacked,
        )
    }

    override fun open(file: ArchiveEntry): InputStream {
        failures[file]?.let { throw FsErrorException(it.error) }
        return named { dictionaries.within { archive.getInputStream(packed.getValue(file)) } }
    }

    override fun close() = source.close()

    private companion object {
        val LOCK = SevenZMethod.AES256SHA256

        /** The others are filters, which take any bytes. */
        val PACKERS =
            setOf(
                SevenZMethod.LZMA,
                SevenZMethod.LZMA2,
                SevenZMethod.BZIP2,
                SevenZMethod.DEFLATE,
                SevenZMethod.DEFLATE64,
            )

        /** 7-Zip gives a run a dictionary up to twice as long as the run, and each is opened twice. */
        const val PER_BYTE = 8
        val ABOUT_A_RUN = setOf(FsError.Damaged, FsError.PasswordNeeded, FsError.TooMuchMemory, FsError.Unsupported)

        /** Set by 7-Zip on Unix: the upper half is then the file's mode. */
        const val HAS_UNIX_MODE = 0x8000
        const val UNIX_MODE_AT = 16
    }
}

/** Runs [block], naming the failures that Commons Compress has no error of its own for, or that only 7z has. */
private inline fun <T> named(block: () -> T): T =
    try {
        block()
    } catch (
        @Suppress("SwallowedException") e: PasswordRequiredException, // it says nothing more
    ) {
        throw FsErrorException(FsError.PasswordNeeded)
    } catch (e: IOException) {
        val isUnknownMethod = UNKNOWN_METHOD.any { e.message.orEmpty().startsWith(it) }
        throw if (isUnknownMethod) FsErrorException(FsError.Unsupported) else e
    }

private val UNKNOWN_METHOD = listOf("Unsupported compression method", "Multi input/output stream coders")
