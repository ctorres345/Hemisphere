package io.github.ctorres345.hemisphere.core.testing

import io.github.ctorres345.hemisphere.core.data.crash.CrashReportRepository

/** Keeps the report in memory. A saved error is reported as its class name. */
class FakeCrashReportRepository(
    var saved: String? = null,
) : CrashReportRepository {
    override fun save(error: Throwable) {
        saved = error.javaClass.name
    }

    override suspend fun report(): String? = saved

    override suspend fun delete() {
        saved = null
    }
}
