package io.github.ctorres345.hemisphere.core.data.crash

/** Enough to see where a crash began, also when a function called itself until the stack was full. */
private const val MAX_FRAMES = 100

private const val MAX_CAUSES = 10

/** The text the user reads and sends. It never holds an exception's message, only that there was one. */
internal fun crashReport(
    error: Throwable,
    source: CrashSource,
): String =
    buildString {
        appendLine("Hemisphere crash report")
        appendLine("Report it at: https://github.com/ctorres345/Hemisphere/issues")
        appendLine()
        appendLine("App: ${source.appVersion}")
        appendLine("Android: ${source.android}")
        appendLine("Device: ${source.device}")
        appendLine()
        // A cause can point back at an error above it, so their number is limited.
        val errors = generateSequence(error) { it.cause }.take(MAX_CAUSES).toList()
        errors.forEachIndexed { index, each ->
            if (index > 0) append("Caused by: ")
            append(each.javaClass.name)
            appendLine(if (each.message == null) "" else " (message left out)")
            appendFrames(each.stackTrace, above = errors.getOrNull(index - 1)?.stackTrace.orEmpty())
        }
    }.trimEnd()

/** The frames of one error, without those at its end that the error [above] it has too. */
private fun StringBuilder.appendFrames(
    frames: Array<out StackTraceElement>,
    above: Array<out StackTraceElement>,
) {
    val shared =
        frames
            .reversed()
            .zip(above.reversed())
            .takeWhile { (a, b) -> a == b }
            .size
    val shown = frames.dropLast(shared).take(MAX_FRAMES)
    shown.forEach { appendLine("  at $it") }
    val left = frames.size - shown.size
    if (left > 0) appendLine("  ... $left more")
}
