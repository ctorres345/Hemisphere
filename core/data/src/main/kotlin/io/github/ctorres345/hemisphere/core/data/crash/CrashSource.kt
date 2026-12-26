package io.github.ctorres345.hemisphere.core.data.crash

/** What crashed, and on what. */
internal data class CrashSource(
    val appVersion: String,
    val android: String,
    val device: String,
)
