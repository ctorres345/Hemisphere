package io.github.ctorres345.hemisphere.core.ftp.files

/** The paths a client types: `/` is the shared folder, and nothing is above it. */
internal object SharedPaths {
    /**
     * The names from the shared folder to [text], which starts at [current] unless it begins with `/`. A `..` at the
     * shared folder stays there, as it does at the root of any disk.
     */
    fun resolve(
        current: List<String>,
        text: String,
    ): List<String> {
        val names = if (text.startsWith('/')) mutableListOf() else current.toMutableList()
        for (part in text.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> names.removeLastOrNull()
                else -> names += part
            }
        }
        return names
    }

    fun toText(names: List<String>): String = names.joinToString("/", prefix = "/")
}
