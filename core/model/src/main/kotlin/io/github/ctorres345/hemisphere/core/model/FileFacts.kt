package io.github.ctorres345.hemisphere.core.model

import java.time.Duration

/** What only the inside of a file tells about it, for the kinds of file that Android can read. */
sealed interface FileFacts {
    /** A picture's size in pixels, upright. */
    data class Picture(
        val width: Int,
        val height: Int,
    ) : FileFacts

    /** A video's size in pixels, upright, and how long it plays. Each is null when the file does not say. */
    data class Video(
        val width: Int?,
        val height: Int?,
        val length: Duration?,
    ) : FileFacts

    /** The app in an APK. [version] is the one people see, such as "1.2.3"; null when the APK has none. */
    data class App(
        val name: String,
        val version: String?,
    ) : FileFacts
}
