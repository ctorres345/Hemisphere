package io.github.ctorres345.hemisphere.core.fs

import io.github.ctorres345.hemisphere.core.fs.testing.MemoryChannel
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.channels.SeekableByteChannel

/**
 * A document tree in memory that behaves like Android's storage provider where it matters to
 * [SafProvider]: a create, rename or move onto a taken name (case folded) quietly picks `name (1)`,
 * and [renames] lets a test make the provider save another name than the one asked for. Ids are
 * `doc-N`, not path-structured, unless the test builds the provider with `pathIds`.
 */
internal class FakeDocumentStore(
    val rootId: String = "root",
) : DocumentStore {
    private class Node(
        var name: String,
        val folder: Boolean,
        var parent: String?,
        var bytes: ByteArray = ByteArray(0),
    )

    private val nodes = mutableMapOf(rootId to Node("", folder = true, parent = null))
    private var next = 0

    /** Applied to every name a create or rename is asked for: a provider that changes names. */
    var renames: (String) -> String = { it }

    /** When true, every call throws `SecurityException`, as after the grant is revoked. */
    var revoked = false

    /** When true, a rename that would put a name back (an undo) fails. */
    var failRenames = false

    /** The rename call (counted from 1) that throws, as a provider that fails half-way does. */
    var throwOnRename: Int? = null

    /** Every move throws. */
    var throwOnMove = false
    private var renameCalls = 0

    /** How many times each call ran, for tests that check what the provider did. */
    val calls = mutableListOf<String>()

    private fun record(call: String) {
        calls += call
        if (revoked) throw SecurityException("grant revoked")
    }

    override fun query(id: String): DocumentRow? {
        record("query")
        return nodes[id]?.let { rowOf(id, it) }
    }

    override fun children(id: String): List<DocumentRow> {
        record("children")
        val node = nodes[id] ?: throw FileNotFoundException(id)
        if (!node.folder) return emptyList()
        return nodes.filter { it.value.parent == id }.map { (childId, child) -> rowOf(childId, child) }
    }

    override fun create(
        parentId: String,
        mimeType: String,
        name: String,
    ): String {
        record("create")
        val parent = nodes[parentId] ?: throw FileNotFoundException(parentId)
        require(parent.folder) { "parent is a file" }
        val id = "doc-${next++}"
        nodes[id] =
            Node(unique(parentId, renames(name), except = null), mimeType == DocumentStore.MIME_FOLDER, parentId)
        return id
    }

    override fun rename(
        id: String,
        name: String,
    ): String {
        record("rename")
        check(!failRenames) { "rename refused" }
        renameCalls++
        check(renameCalls != throwOnRename) { "rename failed" }
        val node = nodes[id] ?: throw FileNotFoundException(id)
        // Like Android's storage provider on FAT, the entry's own name counts as taken, so a case-only
        // rename picks `name (1)`.
        val asked = renames(name)
        node.name = unique(node.parent!!, asked, except = id.takeIf { asked == node.name })
        return id
    }

    override fun move(
        id: String,
        fromParentId: String,
        toParentId: String,
    ): String {
        record("move")
        check(!throwOnMove) { "move failed" }
        val node = nodes[id] ?: throw FileNotFoundException(id)
        require(node.parent == fromParentId && nodes[toParentId]?.folder == true) { "bad move" }
        node.name = unique(toParentId, node.name, except = id)
        node.parent = toParentId
        return id
    }

    override fun delete(id: String) {
        record("delete")
        if (nodes.remove(id) == null) throw FileNotFoundException(id)
        nodes
            .filter { it.value.parent == id }
            .keys
            .toList()
            .forEach(::delete)
    }

    override fun openRead(id: String): InputStream {
        record("openRead")
        return ByteArrayInputStream((nodes[id] ?: throw FileNotFoundException(id)).bytes)
    }

    /** `false` makes every document a stream that cannot seek, as a provider that serves pipes does. */
    var canSeek = true

    override fun openRandomAccess(id: String): SeekableByteChannel? {
        record("openRandomAccess")
        val bytes = (nodes[id] ?: throw FileNotFoundException(id)).bytes
        return if (canSeek) MemoryChannel(bytes) else null
    }

    override fun uri(id: String): String = "content://fake/tree/$rootId/document/$id"

    override fun openWrite(
        id: String,
        truncate: Boolean,
    ): OutputStream {
        record("openWrite")
        val node = nodes[id] ?: throw FileNotFoundException(id)
        if (truncate) node.bytes = ByteArray(0)
        return object : OutputStream() {
            private val buffer = ByteArrayOutputStream()
            private var closed = false

            override fun write(b: Int) {
                if (closed) throw IOException("closed")
                buffer.write(b)
            }

            override fun close() {
                if (closed) return
                closed = true
                node.bytes = buffer.toByteArray()
            }
        }
    }

    var free: Long? = 1_000_000L

    override fun freeBytes(): Long? = free

    /** Removes [id] behind the provider's back, as another app would. */
    fun removeOutside(id: String) {
        nodes.remove(id)
    }

    /** Every name in the tree, as `parent/child` paths, for checks that nothing was left behind. */
    fun allNames(): List<String> =
        nodes.keys
            .filter { it != rootId }
            .map(::pathOf)
            .sorted()

    private fun pathOf(id: String): String {
        val node = nodes.getValue(id)
        val parent = node.parent
        return if (parent == null || parent == rootId) node.name else pathOf(parent) + "/" + node.name
    }

    private fun unique(
        parentId: String,
        name: String,
        except: String?,
    ): String {
        val taken =
            nodes
                .filter { it.value.parent == parentId && it.key != except }
                .map { it.value.name.uppercase() }
                .toSet()
        if (name.uppercase() !in taken) return name
        val ext = if ('.' in name.drop(1)) "." + name.substringAfterLast('.') else ""
        val base = name.dropLast(ext.length)
        return generateSequence(1) { it + 1 }.map { "$base ($it)$ext" }.first { it.uppercase() !in taken }
    }

    private fun rowOf(
        id: String,
        node: Node,
    ) = DocumentRow(id, node.name, node.folder, if (node.folder) null else node.bytes.size.toLong(), 1L)
}
