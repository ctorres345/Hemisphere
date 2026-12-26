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

    /** Large ones often come in parts: `a.part1.rar`, `a.part2.rar`, or `a.rar`, `a.r00`, `a.r01`. */
    Rar("rar"),
    Tar("tar"),
    TarGzip("tar.gz", "tgz"),
    TarBzip2("tar.bz2", "tbz2", "tbz"),
    TarXz("tar.xz", "txz"),

    /** The image of a disc, which other apps such as emulators open whole. */
    Iso("iso"),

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
         * at the end of a name. All parts of a set have the same one.
         */
        fun folderName(name: String): String? =
            typeAndRest(name)?.let { (_, rest) -> partOf(name)?.set?.trimEnd('.', ' ')?.ifBlank { null } ?: rest }

        /** Whether the archive called [name] may be one of a set of files that only make an archive together. */
        fun mayHaveParts(name: String): Boolean = of(name) == Rar

        /**
         * The files that make up the archive called [name], in their order, out of all [names] in its folder. Any
         * part of a set will do. One that is missing is not told: reading the archive finds that out.
         */
        fun partsOf(
            name: String,
            names: Collection<String>,
        ): List<String> {
            val part = partOf(name)
            return when {
                part != null -> numberedParts(part, names)
                mayHaveParts(name) -> listOf(name) + laterParts(name, names)
                else -> listOf(name)
            }
        }

        /** `a.part1.rar`, `a.part2.rar` and so on, in which [part] is one. */
        private fun numberedParts(
            part: Part,
            names: Collection<String>,
        ): List<String> =
            names
                .mapNotNull(::partOf)
                .filter { it.set.equals(part.set, ignoreCase = true) }
                // `part9` can be followed by `part10`. Of `part1` and `part01`, the one written like [part] counts.
                .sortedWith(compareBy({ it.number }, { it.digits != part.digits }))
                .distinctBy { it.number }
                .map { it.name }
                .ifEmpty { listOf(part.name) }

        /** `a.r00`, `a.r01` and so on, which follow the file called [first]. */
        private fun laterParts(
            first: String,
            names: Collection<String>,
        ): List<String> =
            names
                .mapNotNull(::laterPartOf)
                .filter { it.set.equals(first.substringBeforeLast('.'), ignoreCase = true) }
                .sortedBy { it.number }
                // Behind a gap can be the parts of something else: `a.z01` belongs to `a.zip`.
                .filterIndexed { index, part -> part.number == FIRST_LATER_PART + index }
                .map { it.name }

        private class Part(
            val name: String,
            val set: String,
            val number: Int,
            val digits: Int = 0,
        )

        private fun partOf(name: String): Part? =
            PART.matchEntire(name)?.destructured?.let { (set, number) ->
                Part(name, set, number.toInt(), number.length)
            }

        /** `a.r00` to `a.r99`, and then `a.s00`. */
        private fun laterPartOf(name: String): Part? =
            LATER_PART.matchEntire(name)?.destructured?.let { (set, letter, number) ->
                Part(name, set, letter.lowercase().single().code * PARTS_PER_LETTER + number.toInt())
            }

        private const val PARTS_PER_LETTER = 100
        private const val FIRST_LATER_PART = 'r'.code * PARTS_PER_LETTER
        private val PART = Regex("(.+)\\.part(\\d{1,5})\\.rar", RegexOption.IGNORE_CASE)
        private val LATER_PART = Regex("(.+)\\.([r-z])(\\d\\d)", RegexOption.IGNORE_CASE)

        private fun typeAndRest(name: String): Pair<ArchiveType, String>? =
            entries
                .firstNotNullOfOrNull { type ->
                    type.endings
                        .firstOrNull { name.endsWith(it, ignoreCase = true) }
                        ?.let { type to name.dropLast(it.length).trimEnd('.', ' ') }
                }?.takeIf { (_, rest) -> rest.isNotBlank() }
    }
}

/** Whether an archive of this type can be opened with a password. No free library opens a rar that has one. */
val ArchiveType.opensWithPassword: Boolean get() = this == ArchiveType.Zip || this == ArchiveType.SevenZip

/** Whether this is a file that can be extracted, by its name. */
val Entry.isExtractable: Boolean get() = kind == Entry.Kind.File && ArchiveType.of(name) != null
