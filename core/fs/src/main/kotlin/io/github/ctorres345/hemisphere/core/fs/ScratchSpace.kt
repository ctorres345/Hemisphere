package io.github.ctorres345.hemisphere.core.fs

import java.io.File
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.channels.SeekableByteChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.WRITE

/**
 * Private room on internal storage for bytes a job has to seek in or wants to keep for a while (architecture §3
 * "Random access"). Calls block and fail with `IOException`.
 */
interface ScratchSpace {
    /** How many bytes still fit. */
    fun free(): Long

    /** An empty file to write and read. It has no name and is gone once closed, or when the app dies. */
    fun create(): SeekableByteChannel
}

/** Scratch files in [folder]. */
internal class LocalScratchSpace(
    private val folder: File,
) : ScratchSpace {
    override fun free(): Long = usableBytes(made()) ?: 0

    override fun create(): SeekableByteChannel {
        val file = Files.createTempFile(made().toPath(), null, null)
        try {
            return FileChannel.open(file, READ, WRITE)
        } finally {
            // An open file keeps its bytes until it is closed, so nothing is ever left to clean up.
            Files.delete(file)
        }
    }

    private fun made(): File =
        folder.apply { if (!isDirectory && !mkdirs() && !isDirectory) throw IOException("no scratch folder") }
}
