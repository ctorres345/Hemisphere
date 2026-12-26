package io.github.ctorres345.hemisphere.core.domain.text

/**
 * Where each row of a long text starts, to show it a few rows at a time. A row is a line, or a part of one that is
 * too long to lay out at once.
 */
class TextRows private constructor(
    private val starts: IntArray,
    private val length: Int,
) {
    val count: Int get() = starts.size

    /** The place of row [index] in the text, with its line break. */
    fun range(index: Int): IntRange = starts[index] until (starts.getOrNull(index + 1) ?: length)

    /** The row that has the character at [offset]. */
    fun rowAt(offset: Int): Int = starts.binarySearch(offset).let { if (it >= 0) it else -it - 2 }

    companion object {
        const val MAX_ROW = 1_000

        fun of(text: String): TextRows {
            var starts = IntArray(text.length / GUESSED_ROW + 1)
            var count = 0
            var start = 0
            do {
                if (count == starts.size) starts = starts.copyOf(count * 2)
                starts[count++] = start
                start = text.endOfRow(start)
            } while (start < text.length)
            return TextRows(starts.copyOf(count), text.length)
        }

        /** After the line from [start], or [MAX_ROW] characters on, but never between the halves of an emoji. */
        private fun String.endOfRow(start: Int): Int {
            val longest = minOf(start + MAX_ROW, length)
            var end = start
            while (end < longest) if (this[end++] == '\n') return end
            return if (end < length && this[end].isLowSurrogate()) end - 1 else end
        }

        private const val GUESSED_ROW = 40
    }
}
