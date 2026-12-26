package io.github.ctorres345.hemisphere

import androidx.navigation3.runtime.NavKey
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.decodeFsPath
import kotlinx.serialization.Serializable

/** Top-level screens on the app back stack (architecture §7). */
@Serializable
data object BrowserKey : NavKey

/** Asks for storage access (ADR 0002). Shown until access is granted, and again if it is revoked. */
@Serializable
data object AccessKey : NavKey

/** The Settings screen, opened from Places. */
@Serializable
data object SettingsKey : NavKey

/** The licenses of the app and its libraries, opened from Settings. */
@Serializable
data object LicensesKey : NavKey

/** The Trash screen, opened from Places. */
@Serializable
data object TrashKey : NavKey

/** The text editor, opened from a file's menu. [path] is the file, in the string form of its `FsPath`. */
@Serializable
data class EditorKey(
    val path: String,
) : NavKey {
    /** The app wrote [path] itself, so it can always be read. */
    val file: FsPath
        get() =
            when (val read = decodeFsPath(path)) {
                is FsResult.Ok -> read.value
                is FsResult.Err -> error("not a path")
            }
}

/** "Share over Wi-Fi", opened from Places. */
@Serializable
data object FtpKey : NavKey
