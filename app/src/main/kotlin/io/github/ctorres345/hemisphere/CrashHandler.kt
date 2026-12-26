package io.github.ctorres345.hemisphere

import io.github.ctorres345.hemisphere.core.data.crash.CrashReportRepository
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Saves a report when the app crashes (ADR 0008), then lets [next], Android's own handler, end the app as always.
 * Only the first crash of a process is saved: one that follows on another thread is its result.
 */
internal class CrashHandler(
    private val reports: CrashReportRepository,
    private val next: Thread.UncaughtExceptionHandler?,
) : Thread.UncaughtExceptionHandler {
    private val crashed = AtomicBoolean()

    override fun uncaughtException(
        thread: Thread,
        error: Throwable,
    ) {
        // Without room or memory for a report, the crash must still reach Android.
        if (crashed.compareAndSet(false, true)) runCatching { reports.save(error) }
        next?.uncaughtException(thread, error)
    }
}
