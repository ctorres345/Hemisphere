package io.github.ctorres345.hemisphere.core.fs

import org.junit.Assert.assertEquals
import org.junit.Test

/** The removable-volume rows of the provider table in architecture §3. */
class ProviderChoiceTest {
    @Test
    fun `on Android 11+ Local needs a readable and writable path`() {
        for (sdk in listOf(30, 34, 36)) {
            assertEquals(ProviderChoice.Local, chooseProvider(readable = true, writable = true, sdkInt = sdk))
        }
    }

    @Test
    fun `on Android 11+ a readable path that is not writable gets SAF`() {
        assertEquals(ProviderChoice.Saf, chooseProvider(readable = true, writable = false, sdkInt = 34))
    }

    @Test
    fun `on Android 11+ an unreadable path gets SAF`() {
        assertEquals(ProviderChoice.Saf, chooseProvider(readable = false, writable = false, sdkInt = 34))
    }

    @Test
    fun `on Android 8 to 10 a readable path is enough for the legacy provider`() {
        for (sdk in 26..29) {
            assertEquals(
                ProviderChoice.LegacyRemovable,
                chooseProvider(readable = true, writable = false, sdkInt = sdk),
            )
            assertEquals(ProviderChoice.LegacyRemovable, chooseProvider(readable = true, writable = true, sdkInt = sdk))
        }
    }

    @Test
    fun `on Android 8 to 10 an unreadable path gets SAF`() {
        assertEquals(ProviderChoice.Saf, chooseProvider(readable = false, writable = false, sdkInt = 29))
    }
}
