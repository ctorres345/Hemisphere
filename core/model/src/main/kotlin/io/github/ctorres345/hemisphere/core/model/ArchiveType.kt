package io.github.ctorres345.hemisphere.core.model

/**
 * The archives Hemisphere can extract, each with the end of its files' names. A new one also needs its
 * `ArchiveFormat` in `core:archive`; nothing else asks which type a file is.
 */
enum class ArchiveType(
    val extension: String,
) {
    Zip("zip"),
    ;

    companion object {
        /** The type of a file called [name], or `null` for one that cannot be extracted. */
        fun of(name: String): ArchiveType? =
            entries.firstOrNull { name.endsWith(".${it.extension}", ignoreCase = true) && folderName(name) != null }

        /**
         * The folder an archive called [name] is extracted into: its name without the ending. `null` when nothing is
         * left. The dots and spaces before the ending go too, as FAT cards allow neither at the end of a name.
         */
        fun folderName(name: String): String? =
            name.substringBeforeLast('.').trimEnd('.', ' ').takeIf { it.isNotBlank() }
    }
}

/** Whether this is a file that can be extracted, by its name. */
val Entry.isExtractable: Boolean get() = kind == Entry.Kind.File && ArchiveType.of(name) != null
