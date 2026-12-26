package io.github.ctorres345.hemisphere.core.fs.preview

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Previews as files in [folder], no more than [maxBytes] of them: the ones not used for the longest time go first. A
 * file's name says nothing about what it shows. Android may delete any of them at any time. All calls block.
 */
internal class PreviewDiskCache(
    private val folder: File,
    private val maxBytes: Long = MAX_BYTES,
) {
    /** How much [folder] holds, counted at the first write; null until then. */
    private var stored: Long? = null

    operator fun get(key: PreviewKey): Bitmap? {
        val file = fileOf(key)
        // Null when there is no such file, or not a whole one.
        return BitmapFactory.decodeFile(file.path)?.also { file.setLastModified(System.currentTimeMillis()) }
    }

    /** Keeps [preview], unless there is no room to: it is then made again the next time. */
    operator fun set(
        key: PreviewKey,
        preview: Bitmap,
    ) {
        // In memory first: a write straight to a full disk would say so only by its result.
        val bytes = ByteArrayOutputStream().also { preview.compress(FORMAT, QUALITY, it) }.toByteArray()
        try {
            folder.mkdirs()
            // Under its own name only once it is whole.
            val part = File.createTempFile("part", null, folder)
            try {
                part.writeBytes(bytes)
                if (part.renameTo(fileOf(key))) makeRoomFor(bytes.size)
            } finally {
                part.delete()
            }
        } catch (
            @Suppress("SwallowedException") e: IOException, // full, or emptied by Android meanwhile
        ) {
            return
        }
    }

    @Synchronized
    private fun makeRoomFor(written: Int) {
        val total = stored?.plus(written) ?: folder.files().sumOf { it.length() }
        stored = if (total > maxBytes) trim() else total
    }

    /** Deletes the oldest until there is room for a while, and says how much is left. */
    private fun trim(): Long {
        val files = folder.files().sortedBy { it.lastModified() }
        var left = files.sumOf { it.length() }
        for (file in files) {
            if (left <= maxBytes * KEPT_WHEN_FULL) break
            left -= file.length()
            file.delete()
        }
        return left
    }

    private fun fileOf(key: PreviewKey): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(key.toString().encodeToByteArray())
        return folder.resolve(hash.joinToString("") { "%02x".format(it) })
    }

    private fun File.files(): List<File> = listFiles().orEmpty().toList()

    private companion object {
        const val MAX_BYTES = 64L * 1024 * 1024
        const val QUALITY = 85
        const val KEPT_WHEN_FULL = 0.75

        @Suppress("DEPRECATION") // WEBP is all there is before Android 11.
        val FORMAT =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                Bitmap.CompressFormat.WEBP
            }
    }
}
