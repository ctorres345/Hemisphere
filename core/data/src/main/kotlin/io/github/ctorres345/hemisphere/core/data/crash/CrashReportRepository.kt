package io.github.ctorres345.hemisphere.core.data.crash

/** The report of the last crash, kept on the device until the user closes it (ADR 0008). */
interface CrashReportRepository {
    /**
     * Saves a report of [error] in place of an older one. It holds no exception messages, which can name files.
     * It blocks and can throw: the process is about to end, so nothing can run after it.
     */
    fun save(error: Throwable)

    /** Null when the app did not crash, or when the report cannot be read. */
    suspend fun report(): String?

    suspend fun delete()
}
