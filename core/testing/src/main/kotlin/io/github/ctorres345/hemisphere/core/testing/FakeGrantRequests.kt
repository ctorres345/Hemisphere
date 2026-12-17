package io.github.ctorres345.hemisphere.core.testing

import io.github.ctorres345.hemisphere.core.fs.GrantRequest
import io.github.ctorres345.hemisphere.core.fs.GrantRequests
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** A [GrantRequests] that only records what was asked for, in order. */
class FakeGrantRequests : GrantRequests {
    val sent = mutableListOf<GrantRequest>()

    override val requests: Flow<GrantRequest> = emptyFlow()

    override fun request(request: GrantRequest) {
        sent += request
    }
}
