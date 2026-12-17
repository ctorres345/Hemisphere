package io.github.ctorres345.hemisphere.core.fs

import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.SyncFailedException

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
        // A null answer means the id did not change.
        DocumentsContract.renameDocument(resolver, uriOf(id), name)?.let(DocumentsContract::getDocumentId) ?: id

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

    override fun openWrite(
        id: String,
        truncate: Boolean,
    ): OutputStream {
        val fd =
            resolver.openFileDescriptor(uriOf(id), if (truncate) "wt" else "w")
                ?: throw FileNotFoundException("no stream")
        return SyncedSink(fd)
    }

    override fun freeBytes(): Long? {
        val tree = DocumentsContract.getTreeDocumentId(treeUri)
        val roots = DocumentsContract.buildRootsUri(treeUri.authority ?: return null)
        return runCatching {
            resolver.query(roots, ROOT_COLUMNS, null, null, null)?.use { cursor ->
                val idColumn = cursor.getColumnIndex(Root.COLUMN_DOCUMENT_ID)
                val freeColumn = cursor.getColumnIndex(Root.COLUMN_AVAILABLE_BYTES)
                generateSequence { if (cursor.moveToNext()) cursor else null }
                    .filter { idColumn >= 0 && freeColumn >= 0 && !it.isNull(freeColumn) }
                    .map { it.getString(idColumn).orEmpty() to it.getLong(freeColumn) }
                    .filter { (rootId, _) -> rootId.isNotEmpty() && (tree == rootId || tree.startsWith(rootId)) }
                    .maxByOrNull { (rootId, _) -> rootId.length }
                    ?.second
            }
        }.getOrNull()
    }

    private fun rowOf(cursor: Cursor): DocumentRow {
        val mime = cursor.getString(cursor.getColumnIndexOrThrow(Document.COLUMN_MIME_TYPE))
        val sizeColumn = cursor.getColumnIndexOrThrow(Document.COLUMN_SIZE)
        val modifiedColumn = cursor.getColumnIndexOrThrow(Document.COLUMN_LAST_MODIFIED)
        return DocumentRow(
            id = cursor.getString(cursor.getColumnIndexOrThrow(Document.COLUMN_DOCUMENT_ID)),
            name = cursor.getString(cursor.getColumnIndexOrThrow(Document.COLUMN_DISPLAY_NAME)).orEmpty(),
            isFolder = mime == Document.MIME_TYPE_DIR,
            size = if (cursor.isNull(sizeColumn)) null else cursor.getLong(sizeColumn),
            modifiedMs = if (cursor.isNull(modifiedColumn)) null else cursor.getLong(modifiedColumn),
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
                    fd.fileDescriptor.sync()
                } catch (
                    @Suppress("SwallowedException") e: SyncFailedException, // a pipe: see the class comment
                ) {
                    Unit
                }
            } finally {
                out.close()
                fd.close()
            }
        }
    }

    private companion object {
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
