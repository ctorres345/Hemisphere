package io.github.ctorres345.hemisphere.feature.browser.receive

import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.ReceivedFile
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.feature.browser.BrowserResult
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.reduce
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ReceiveReducerTest {
    private val uris = listOf("content://a/1")
    private val home = FsPath(VolumeId("primary"), listOf("Music"))
    private val files = listOf(ReceivedFile(uris.single(), "a"))

    private fun after(vararg results: ReceiveResult) =
        results.fold(BrowserUiState()) { state, result -> reduce(state, BrowserResult.Receive(result)) }

    @Test
    fun `new files replace those that waited, whose names then come too late`() {
        val newer = listOf("content://a/2")
        val state =
            after(ReceiveResult.Arrived(uris), ReceiveResult.Arrived(newer), ReceiveResult.Described(uris, files))

        assertEquals(Received(newer), state.received)
    }

    @Test
    fun `files that came while others were being queued still wait`() {
        val newer = listOf("content://a/2")
        val state =
            after(ReceiveResult.Arrived(uris), ReceiveResult.Arrived(newer), ReceiveResult.Queued(uris, 1, home))

        assertEquals(Received(newer), state.received)
        assertNotNull(state.message)
    }

    @Test
    fun `names that come after Cancel change nothing`() {
        val state =
            after(ReceiveResult.Arrived(uris), ReceiveResult.Cancelled, ReceiveResult.Described(uris, emptyList()))

        assertEquals(ReceivedEnd.Cancelled, state.received?.end)
        assertNull(state.message)
    }

    @Test
    fun `an end that was told is forgotten, files that still wait are not`() {
        assertNull(after(ReceiveResult.Arrived(uris), ReceiveResult.Cancelled, ReceiveResult.EndHandled).received)
        assertEquals(Received(uris), after(ReceiveResult.Arrived(uris), ReceiveResult.EndHandled).received)
    }
}
