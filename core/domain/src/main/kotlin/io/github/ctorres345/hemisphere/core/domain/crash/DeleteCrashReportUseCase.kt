package io.github.ctorres345.hemisphere.core.domain.crash

import io.github.ctorres345.hemisphere.core.data.crash.CrashReportRepository
import javax.inject.Inject

class DeleteCrashReportUseCase
    @Inject
    constructor(
        private val repository: CrashReportRepository,
    ) {
        suspend operator fun invoke() = repository.delete()
    }
