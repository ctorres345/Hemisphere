package io.github.ctorres345.hemisphere

import android.content.ComponentName
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.test.core.app.ApplicationProvider
import io.github.ctorres345.hemisphere.core.domain.files.LimitedBrowsing
import io.github.ctorres345.hemisphere.core.model.StorageAccessState
import io.github.ctorres345.hemisphere.feature.browser.access.AccessUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Which screen the app starts on, by whether it can browse. */
@RunWith(RobolectricTestRunner::class)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34])
class BehindAccessTest {
    private val compose = createComposeRule()

    // The app's manifest does not merge test dependencies: see LiveThemeTest.
    private val testActivity =
        object : ExternalResource() {
            override fun before() {
                val context = ApplicationProvider.getApplicationContext<Context>()
                shadowOf(context.packageManager)
                    .addActivityIfNotPresent(ComponentName(context, ComponentActivity::class.java))
            }
        }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(testActivity).around(compose)

    private var stack: NavBackStack<NavKey>? = null

    @Test
    fun `the app starts on the access screen, and moves to Browser once it can browse`() {
        var canBrowse by mutableStateOf<Boolean?>(null)
        compose.setContent { BehindAccess(canBrowse, limitedChosen = false) { stack = it } }
        compose.waitForIdle()
        assertEquals(null, stack)

        canBrowse = false
        compose.waitForIdle()
        assertEquals(listOf(AccessKey), stack?.toList())

        canBrowse = true
        compose.waitForIdle()
        assertEquals(listOf(BrowserKey), stack?.toList())
    }

    @Test
    fun `a restored stack is kept when it is known only later that the app can browse`() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            var canBrowse by remember { mutableStateOf<Boolean?>(null) }
            LaunchedEffect(Unit) { canBrowse = true }
            BehindAccess(canBrowse, limitedChosen = false) { stack = it }
        }
        compose.runOnIdle { stack?.add(SettingsKey) }

        restoration.emulateSavedInstanceStateRestore()

        compose.runOnIdle { assertEquals(listOf(BrowserKey, SettingsKey), stack?.toList()) }
    }

    @Test
    fun `a card that goes away and comes back keeps every open screen`() {
        var access by mutableStateOf(limited(LimitedBrowsing.Chosen))
        compose.setContent { BehindAccess(access.canBrowse, access.limitedChosen) { stack = it } }
        compose.runOnIdle { stack?.add(SettingsKey) }

        listOf(LimitedBrowsing.Unavailable, LimitedBrowsing.Offered, LimitedBrowsing.Chosen).forEach {
            access = limited(it)
            compose.runOnIdle { assertEquals("$it", listOf(BrowserKey, SettingsKey), stack?.toList()) }
        }
    }

    @Test
    fun `a restored stack is kept when the chosen card takes too long to read`() {
        // What AccessViewModel says once the card is read, or once it has waited long enough.
        var read = LimitedBrowsing.Chosen
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            var access by remember { mutableStateOf(limited(null)) }
            LaunchedEffect(Unit) { access = limited(read) }
            BehindAccess(access.canBrowse, access.limitedChosen) { stack = it }
        }
        compose.runOnIdle { stack?.add(SettingsKey) }

        read = LimitedBrowsing.Unavailable
        restoration.emulateSavedInstanceStateRestore()

        compose.runOnIdle { assertEquals(listOf(BrowserKey, SettingsKey), stack?.toList()) }
    }

    @Test
    fun `storage access taken away shows the access screen when nothing else was chosen`() {
        var access by mutableStateOf(limited(LimitedBrowsing.Chosen))
        compose.setContent { BehindAccess(access.canBrowse, access.limitedChosen) { stack = it } }
        // Granting access ends the choice to go without it, also while a picked card can still be read.
        compose.runOnIdle { access = access.copy(access = StorageAccessState.Granted) }
        compose.runOnIdle { stack?.add(SettingsKey) }

        access = limited(LimitedBrowsing.Unavailable)

        compose.runOnIdle { assertEquals(listOf(AccessKey), stack?.toList()) }
    }

    private fun limited(limited: LimitedBrowsing?) = AccessUiState(StorageAccessState.Denied, limited = limited)
}
