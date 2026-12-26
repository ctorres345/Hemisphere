package io.github.ctorres345.hemisphere.core.fs

import java.io.InputStream
import java.io.OutputStream
import java.nio.channels.SeekableByteChannel

/** One document as a SAF provider describes it. */
internal data class DocumentRow(
    val id: String,
    val name: String,
    val isFolder: Boolean,
    val size: Long? = null,
    /** Milliseconds since the epoch, or `null` when the provider does not say. */
    val modifiedMs: Long? = null,
)

/**
 * The `DocumentsContract` calls [SafProvider] makes, on one granted tree. An interface so the SAF
 * rules (exact names, undo, ref fallback) run in JVM tests against a fake that misbehaves like real
 * providers do.
 *
 * Failures are thrown, as the platform throws them: `FileNotFoundException` for a missing document,
 * `SecurityException` when the grant is gone, anything else for other failures. [SafProvider] maps them.
 */
internal interface DocumentStore {
    /** The document, or `null` when it does not exist (or is not under the tree). */
    fun query(id: String): DocumentRow?

    /** The children of folder [id]. Throws `FileNotFoundException` when it is missing. */
    fun children(id: String): List<DocumentRow>

    /** Makes a document in [parentId] and returns its id. The provider may change [name]. */
    fun create(
        parentId: String,
        mimeType: String,
        name: String,
    ): String

    /** Renames [id] and returns its id afterwards, which may be new. The provider may change [name]. */
    fun rename(
        id: String,
        name: String,
    ): String

    /** Moves [id] from [fromParentId] into [toParentId], keeping its name, and returns its new id. */
    fun move(
        id: String,
        fromParentId: String,
        toParentId: String,
    ): String

    /** Deletes [id], with everything in it for a folder. */
    fun delete(id: String)

    fun openRead(id: String): InputStream

    /** [id] to read in any order, or `null` when its provider serves it as a stream that cannot seek. */
    fun openRandomAccess(id: String): SeekableByteChannel?

    /** The `content://` URI of [id] under the tree's grant, for another app to read. */
    fun uri(id: String): String

    /**
     * Opens [id] for writing, emptying it first when [truncate]. `close()` returns once the bytes are
     * synced, as `Sink` requires.
     */
    fun openWrite(
        id: String,
        truncate: Boolean,
    ): OutputStream

    /** Free bytes on the storage behind the tree, or `null` when the provider does not report it. */
    fun freeBytes(): Long?

    companion object {
        const val MIME_FOLDER = "vnd.android.document/directory"

        /**
         * The type every file is created with: a provider adds no extension for it and does not swap
         * one it does not know, so `a.weird-ext`, `README` and `.nomedia` keep their names.
         */
        const val MIME_BYTES = "application/octet-stream"
    }
}
