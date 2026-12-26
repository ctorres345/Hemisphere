package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import java.time.Instant

/**
 * What an archive holds, as folders. An archive is a flat list of paths that anyone can write, so this is where a
 * path becomes names: no name is empty, `.` or `..`, and none has a `/`, so nothing in the tree is outside it.
 * [leftOut] has the paths of the entries that could not be put in it.
 */
internal class ArchiveTree private constructor(
    private val root: Node,
    val leftOut: List<String>,
) : ArchiveContents {
    /** A folder, or with [file] a file. */
    class Node(
        val file: ArchiveEntry? = null,
    ) {
        /** What the folder holds; `null` for a file. */
        val children: MutableMap<String, Node>? = if (file == null) LinkedHashMap() else null
        var modified: Instant? = file?.modified

        fun entry(name: String) =
            Entry(
                name = name,
                kind = if (file == null) Entry.Kind.Folder else Entry.Kind.File,
                size = file?.size,
                modified = modified,
            )
    }

    override fun list(path: List<String>): List<Entry>? = at(path)?.children?.map { (name, it) -> it.entry(name) }

    override fun entry(path: List<String>): Entry? = at(path)?.entry(path.lastOrNull().orEmpty())

    /** Where [entry] is in the tree; `null` when it was left out, or another file took its place. */
    fun pathOf(entry: ArchiveEntry): List<String>? = namesIn(entry.path).takeIf { at(it)?.file === entry }

    fun at(path: List<String>): Node? = path.fold(root as Node?) { node, name -> node?.children?.get(name) }

    private class Builder(
        private val refuses: (String) -> Boolean,
        private val maxNodes: Long,
    ) {
        val root = Node()
        private var nodes = 0

        /** Puts [entry] in the tree, or answers `false`. */
        fun add(entry: ArchiveEntry): Boolean {
            val names = namesIn(entry.path)
            val isFolder = entry.kind == ArchiveEntry.Kind.Folder
            return when {
                entry.kind == ArchiveEntry.Kind.Special || names.size > MAX_DEPTH -> false
                names.any { it == ".." || '\u0000' in it || refuses(it) } -> false
                names.isEmpty() -> isFolder
                isFolder -> folder(names)?.also { it.modified = entry.modified } != null
                else -> file(names, entry)
            }
        }

        private fun file(
            names: List<String>,
            entry: ArchiveEntry,
        ): Boolean {
            val siblings = folder(names.dropLast(1))?.children ?: return false
            val isFree = siblings[names.last()]?.let { it.file != null } != false
            if (isFree) siblings[names.last()] = counted(Node(entry))
            return isFree
        }

        /** The folder at [names], made when it is not there; `null` when a file is in its way. */
        private fun folder(names: List<String>): Node? =
            names.fold(root as Node?) { parent, name ->
                parent?.children?.getOrPut(name) { counted(Node()) }?.takeIf { it.file == null }
            }

        private fun counted(node: Node): Node {
            if (++nodes > maxNodes) throw FsErrorException(FsError.Unsafe)
            return node
        }
    }

    companion object {
        /** The walk goes one call deeper with each folder, so a path without end would crash it. */
        const val MAX_DEPTH = 64

        /** Files and folders together. A path can name many folders, so the entries alone do not limit them. */
        const val MAX_NODES = 200_000L

        /** A folder takes about 250 bytes of memory, so at most an eighth of the [heap] goes to them. */
        fun maxNodes(heap: Long): Long = minOf(heap / HEAP_PER_NODE, MAX_NODES)

        private const val HEAP_PER_NODE = 2048L

        private fun namesIn(path: String): List<String> = path.split('/').filterNot { it.isEmpty() || it == "." }

        /** Sorts [entries] into folders. [refuses] names a file or folder must not have. */
        fun of(
            entries: List<ArchiveEntry>,
            refuses: (String) -> Boolean,
        ): ArchiveTree {
            val builder = Builder(refuses, maxNodes(Runtime.getRuntime().maxMemory()))
            val leftOut = entries.filterNot(builder::add).map { it.path }
            return ArchiveTree(builder.root, leftOut)
        }
    }
}
