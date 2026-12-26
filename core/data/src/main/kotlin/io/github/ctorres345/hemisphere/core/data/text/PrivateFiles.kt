package io.github.ctorres345.hemisphere.core.data.text

import android.content.Context
import android.util.AtomicFile
import java.io.IOException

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
            AtomicFile(root.resolve(name)).readFully()
        } catch (e: IOException) {
            null
        }

    /** False when it could not be written, as when the device's own storage is full. */
    @Suppress("SwallowedException") // The caller only needs to know that it failed.
    fun write(
        name: String,
        bytes: ByteArray,
    ): Boolean {
        root.mkdirs()
        val file = AtomicFile(root.resolve(name))
        return try {
            val stream = file.startWrite()
            try {
                stream.write(bytes)
                file.finishWrite(stream)
                true
            } catch (e: IOException) {
                file.failWrite(stream)
                false
            }
        } catch (e: IOException) {
            false
        }
    }

    fun delete(name: String) = AtomicFile(root.resolve(name)).delete()

    /** Deletes what was last written before [time], in milliseconds since 1970. */
    fun deleteOlderThan(time: Long) {
        names().filter { root.resolve(it).lastModified() < time }.forEach(::delete)
    }
}
