package io.github.ctorres345.hemisphere.feature.crash

/** @param report the text to offer, or null when there is none. */
data class CrashUiState(
    val report: String? = null,
)

sealed interface CrashIntent {
    /** The user is done with the report: it is deleted. */
    data object Close : CrashIntent
}

sealed interface CrashResult {
    data class Loaded(
        val report: String?,
    ) : CrashResult

    data object Closed : CrashResult
}
