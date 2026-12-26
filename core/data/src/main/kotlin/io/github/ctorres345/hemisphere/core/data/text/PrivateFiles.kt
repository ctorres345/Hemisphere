package io.github.ctorres345.hemisphere.core.data.text

import android.content.Context
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption

/**
 * Small files in [folder] of the app's private storage that Android never backs up. Each write replaces the whole
 * file, or leaves the old one. Everything blocks.
 */
internal class PrivateFiles(
    private val context: Context,
    private val folder: String,
) {
    private val root get() = context.noBackupFilesDir.resolve(folder)

    fun names(): List<String> = root.list().orEmpty().filterNot { "." in it }

    @Suppress("SwallowedException") // There is none, or none that can be read.
    fun read(name: String): ByteArray? =
        try {
            root.resolve(name).readBytes()
        } catch (e: IOException) {
            null
        }

    /**
     * False when it could not be written, as when the device's own storage is full. Not with `AtomicFile`: before
     * Android 11 that writes a new file under its own name, where one cut short looks whole.
     */
    @Suppress("SwallowedException") // The caller only needs to know that it failed.
    fun write(
        name: String,
        bytes: ByteArray,
    ): Boolean {
        root.mkdirs()
        val started = root.resolve(name + STARTED)
        return try {
            FileOutputStream(started).use {
                it.write(bytes)
                it.fd.sync()
            }
            started.renameTo(root.resolve(name)).also { syncNames() }
        } catch (e: IOException) {
            started.delete()
            false
        }
    }

    /** Without this a power cut can take back the new name, though the file's bytes are on storage. */
    private fun syncNames() = FileChannel.open(root.toPath(), StandardOpenOption.READ).use { it.force(true) }

    fun delete(name: String) {
        root.resolve(name).delete()
    }

    /** Deletes all but [count] files, the oldest ones and never [name]. */
    fun keepNewest(
        count: Int,
        name: String,
    ) {
        val others = root.listFiles().orEmpty().filter { it.name != name }
        others.sortedByDescending { it.lastModified() }.drop(count - 1).forEach { it.delete() }
    }

    private companion object {
        const val STARTED = ".new"
    }
}
