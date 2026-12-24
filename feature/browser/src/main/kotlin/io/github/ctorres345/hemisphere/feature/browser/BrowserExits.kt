package io.github.ctorres345.hemisphere.feature.browser

import androidx.compose.runtime.Immutable

/** Where Places leads outside the Browser. Each one is the app's to open, so it is not a [BrowserIntent]. */
@Immutable
data class BrowserExits(
    val onOpenTrash: () -> Unit = {},
    val onOpenSettings: () -> Unit = {},
    /** Asks for storage access, which internal storage needs. */
    val onGrantStorage: () -> Unit = {},
)
