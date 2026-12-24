package io.github.ctorres345.hemisphere

import androidx.navigation3.runtime.NavKey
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
