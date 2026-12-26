package io.github.ctorres345.hemisphere.core.domain.crash

import io.github.ctorres345.hemisphere.core.data.crash.CrashReportRepository
import javax.inject.Inject

/** The report of the last crash, or null when there is none to offer. */
class GetCrashReportUseCase
    @Inject
    constructor(
        private val repository: CrashReportRepository,
    ) {
        suspend operator fun invoke(): String? = repository.report()
    }
