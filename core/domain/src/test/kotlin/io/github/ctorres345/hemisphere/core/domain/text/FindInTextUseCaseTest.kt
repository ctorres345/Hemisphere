package io.github.ctorres345.hemisphere.core.domain.text

import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FindInTextUseCaseTest {
    private suspend fun TestScope.find(
        text: String,
        query: String,
    ) = FindInTextUseCase(StandardTestDispatcher(testScheduler))(text, query)

    @Test
    fun `matches come in order, in any case, and never overlap`() =
        runTest {
            assertEquals(TextMatches(listOf(0, 9)), find("Core and core", "CORE"))
            assertEquals(TextMatches(listOf(0, 2)), find("aaaaa", "aa"))
            assertEquals(TextMatches(listOf(2)), find("a\nb\nc", "b\nc"))
        }

    @Test
    fun `nothing to look for and nothing found give no match`() =
        runTest {
            assertEquals(TextMatches(), find("text", ""))
            assertEquals(TextMatches(), find("text", "z"))
        }

    @Test
    fun `it stops after 10,000 and says that there is more`() =
        runTest {
            val found = find("a".repeat(10_001), "a")
            assertEquals(10_000, found.starts.size)
            assertTrue(found.more)
            assertEquals(false, find("a".repeat(10_000), "a").more)
        }
}
