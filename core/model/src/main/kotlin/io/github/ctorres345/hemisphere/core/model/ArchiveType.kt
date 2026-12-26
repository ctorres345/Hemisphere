package io.github.ctorres345.hemisphere.core.model

/**
 * The archives Hemisphere can extract, each with the [endings] of its files' names, the longer ones before those they
 * end with. A new one also needs its `ArchiveFormat` in `core:archive`; nothing else asks which type a file is.
 */
enum class ArchiveType(
    vararg endings: String,
) {
    Zip("zip"),
    SevenZip("7z"),
    Tar("tar"),
    TarGzip("tar.gz", "tgz"),
    TarBzip2("tar.bz2", "tbz2", "tbz"),
    TarXz("tar.xz", "txz"),

    /** One packed file, not an archive: it has no list and often no name for what it holds. So are the next two. */
    Gzip("gz"),
    Bzip2("bz2"),
    Xz("xz"),
    ;

    private val endings = endings.map { ".$it" }

    companion object {
        /** The type of a file called [name], or `null` for one that cannot be extracted. */
        fun of(name: String): ArchiveType? = typeAndRest(name)?.first

        /**
         * The folder an archive called [name] is extracted into: its name without the whole ending. `null` when it
         * is no archive or nothing is left. The dots and spaces before the ending go too, as FAT cards allow neither
         * at the end of a name.
         */
        fun folderName(name: String): String? = typeAndRest(name)?.second

        private fun typeAndRest(name: String): Pair<ArchiveType, String>? =
            entries
                .firstNotNullOfOrNull { type ->
                    type.endings
                        .firstOrNull { name.endsWith(it, ignoreCase = true) }
                        ?.let { type to name.dropLast(it.length).trimEnd('.', ' ') }
                }?.takeIf { (_, rest) -> rest.isNotBlank() }
    }
}

/** Whether this is a file that can be extracted, by its name. */
val Entry.isExtractable: Boolean get() = kind == Entry.Kind.File && ArchiveType.of(name) != null
