package io.github.ctorres345.hemisphere.feature.browser

import androidx.compose.runtime.Immutable
import io.github.ctorres345.hemisphere.core.model.FsPath

/**
 * Where Places and a file's menu lead outside the Browser. Each one is the app's to open, so it is not a
 * [BrowserIntent].
 */
@Immutable
data class BrowserExits(
    val onOpenTrash: () -> Unit = {},
    /** "Share over Wi-Fi". */
    val onOpenFtp: () -> Unit = {},
    val onOpenSettings: () -> Unit = {},
    /** Opens this file in the text editor. */
    val onEditText: (FsPath) -> Unit = {},
    /** Asks for storage access, which internal storage needs. */
    val onGrantStorage: () -> Unit = {},
)
