package io.github.ctorres345.hemisphere.core.fs

import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.channels.SeekableByteChannel

/** [DocumentStore] over `DocumentsContract` on the tree [treeUri], through [resolver]. */
internal class ResolverDocumentStore(
    private val resolver: ContentResolver,
    private val treeUri: Uri,
) : DocumentStore {
    private fun uriOf(id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id)

    override fun query(id: String): DocumentRow? =
        resolver.query(uriOf(id), COLUMNS, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) rowOf(cursor) else null
        }

    override fun children(id: String): List<DocumentRow> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, id)
        val cursor = resolver.query(uri, COLUMNS, null, null, null) ?: throw FileNotFoundException("no listing")
        return cursor.use { generateSequence { if (it.moveToNext()) rowOf(it) else null }.toList() }
    }

    override fun create(
        parentId: String,
        mimeType: String,
        name: String,
    ): String {
        val uri =
            DocumentsContract.createDocument(resolver, uriOf(parentId), mimeType, name)
                ?: throw IOException("create refused")
        return DocumentsContract.getDocumentId(uri)
    }

    override fun rename(
        id: String,
        name: String,
    ): String =
        DocumentsContract.renameDocument(resolver, uriOf(id), name)?.let(DocumentsContract::getDocumentId)
            ?: throw IOException("rename refused")

    override fun move(
        id: String,
        fromParentId: String,
        toParentId: String,
    ): String {
        val moved =
            DocumentsContract.moveDocument(resolver, uriOf(id), uriOf(fromParentId), uriOf(toParentId))
                ?: throw IOException("move refused")
        return DocumentsContract.getDocumentId(moved)
    }

    override fun delete(id: String) {
        if (!DocumentsContract.deleteDocument(resolver, uriOf(id))) throw IOException("delete refused")
    }

    override fun openRead(id: String): InputStream =
        resolver.openInputStream(uriOf(id)) ?: throw FileNotFoundException("no stream")

    override fun openRandomAccess(id: String): SeekableByteChannel? {
        val fd = resolver.openFileDescriptor(uriOf(id), "r") ?: throw FileNotFoundException("no stream")
        return if (canSeek(fd)) {
            // Closing the channel closes the stream it came from, and that one the descriptor.
            ParcelFileDescriptor.AutoCloseInputStream(fd).channel
        } else {
            fd.close()
            null
        }
    }

    /** A pipe or a socket refuses `lseek` with `ESPIPE`. */
    private fun canSeek(fd: ParcelFileDescriptor): Boolean =
        try {
            Os.lseek(fd.fileDescriptor, 0, OsConstants.SEEK_CUR)
            true
        } catch (
            @Suppress("SwallowedException") e: ErrnoException, // the answer is no
        ) {
            false
        }

    override fun uri(id: String): String = uriOf(id).toString()

    override fun openWrite(
        id: String,
        truncate: Boolean,
    ): OutputStream {
        val fd =
            resolver.openFileDescriptor(uriOf(id), if (truncate) "wt" else "w")
                ?: throw FileNotFoundException("no stream")
        return SyncedSink(fd)
    }

    // The roots list needs MANAGE_DOCUMENTS, which a tree grant does not give, so ask the file system
    // under the granted folder first.
    override fun freeBytes(): Long? = statFree() ?: rootsFree()

    private fun statFree(): Long? =
        runCatching {
            resolver.openFileDescriptor(uriOf(DocumentsContract.getTreeDocumentId(treeUri)), "r")?.use { fd ->
                Os.fstatvfs(fd.fileDescriptor).let { it.f_bavail * it.f_frsize }
            }
        }.getOrNull()

    private fun rootsFree(): Long? {
        val tree = DocumentsContract.getTreeDocumentId(treeUri)
        val roots = DocumentsContract.buildRootsUri(treeUri.authority ?: return null)
        return runCatching {
            resolver.query(roots, ROOT_COLUMNS, null, null, null)?.use { cursor ->
                val idColumn = cursor.getColumnIndex(Root.COLUMN_DOCUMENT_ID)
                val freeColumn = cursor.getColumnIndex(Root.COLUMN_AVAILABLE_BYTES)
                generateSequence { if (cursor.moveToNext()) cursor else null }
                    .filter { idColumn >= 0 && freeColumn >= 0 && !it.isNull(freeColumn) }
                    .map { it.getString(idColumn).orEmpty() to it.getLong(freeColumn) }
                    .filter { (rootId, _) -> rootId.isNotEmpty() && within(tree, rootId) }
                    .maxByOrNull { (rootId, _) -> rootId.length }
                    ?.second
            }
        }.getOrNull()
    }

    private fun rowOf(cursor: Cursor): DocumentRow {
        val mime = cursor.getString(cursor.getColumnIndexOrThrow(Document.COLUMN_MIME_TYPE))
        // Size and modified time are optional columns: some providers leave them out of the cursor.
        val sizeColumn = cursor.getColumnIndex(Document.COLUMN_SIZE)
        val modifiedColumn = cursor.getColumnIndex(Document.COLUMN_LAST_MODIFIED)
        return DocumentRow(
            id = cursor.getString(cursor.getColumnIndexOrThrow(Document.COLUMN_DOCUMENT_ID)),
            name = cursor.getString(cursor.getColumnIndexOrThrow(Document.COLUMN_DISPLAY_NAME)).orEmpty(),
            isFolder = mime == Document.MIME_TYPE_DIR,
            size = cursor.longOrNull(sizeColumn),
            modifiedMs = cursor.longOrNull(modifiedColumn),
        )
    }

    /**
     * Writes to the document's file descriptor and syncs it on close. A provider that hands out a pipe
     * cannot be synced (`EINVAL`): there a clean close counts as synced, as `Sink` allows.
     */
    private class SyncedSink(
        private val fd: ParcelFileDescriptor,
    ) : OutputStream() {
        private val out = FileOutputStream(fd.fileDescriptor)
        private var closed = false

        override fun write(b: Int) = checkOpen().write(b)

        override fun write(
            b: ByteArray,
            off: Int,
            len: Int,
        ) = checkOpen().write(b, off, len)

        override fun flush() = checkOpen().flush()

        private fun checkOpen(): FileOutputStream = if (closed) throw IOException("closed") else out

        override fun close() {
            if (closed) return
            closed = true
            try {
                out.flush()
                try {
                    Os.fsync(fd.fileDescriptor)
                } catch (e: ErrnoException) {
                    // EINVAL is a pipe (see the class comment); any other errno is a real write failure.
                    if (e.errno != OsConstants.EINVAL) throw IOException("sync failed", e)
                }
            } finally {
                try {
                    out.close()
                } finally {
                    fd.close()
                }
            }
        }
    }

    private fun Cursor.longOrNull(column: Int): Long? = if (column < 0 || isNull(column)) null else getLong(column)

    /** [tree] is [rootId] or a document under it (`root:a`, `root/a`), not a root with a longer name. */
    private fun within(
        tree: String,
        rootId: String,
    ): Boolean =
        tree == rootId ||
            (tree.startsWith(rootId) && (rootId.last() in SEPARATORS || tree[rootId.length] in SEPARATORS))

    private companion object {
        const val SEPARATORS = ":/"
        val COLUMNS =
            arrayOf(
                Document.COLUMN_DOCUMENT_ID,
                Document.COLUMN_DISPLAY_NAME,
                Document.COLUMN_MIME_TYPE,
                Document.COLUMN_SIZE,
                Document.COLUMN_LAST_MODIFIED,
            )

        val ROOT_COLUMNS = arrayOf(Root.COLUMN_DOCUMENT_ID, Root.COLUMN_AVAILABLE_BYTES)
    }
}
