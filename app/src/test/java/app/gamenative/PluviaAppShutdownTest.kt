package app.gamenative

import app.gamenative.powercontrol.PowerManager
import app.gamenative.service.SteamService
import io.mockk.every
import io.mockk.just
import io.mockk.mockkObject
import io.mockk.runs
import io.mockk.unmockkObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Every path that ends a game session goes through [PluviaApp.shutdownEnvironment]: exit(), and
 * MainActivity's onDestroy fallback when a task cleared from Recents never reaches exit(). The app
 * process outlives the session, so a display daemon session left running there is adopted by the
 * next launch, which then fails with "'(null)' is not a KMS device".
 */
@RunWith(RobolectricTestRunner::class)
class PluviaAppShutdownTest {
    private lateinit var previousStop: () -> Unit
    private var stops = 0

    @Before
    fun setUp() {
        previousStop = PluviaApp.stopDisplaySession
        PluviaApp.stopDisplaySession = { stops++ }
        // Its driver is set up by the app's onCreate, which these tests don't run
        mockkObject(PowerManager)
        every { PowerManager.stop() } just runs
    }

    @After
    fun tearDown() {
        PluviaApp.stopDisplaySession = previousStop
        SteamService.keepAlive = false
        unmockkObject(PowerManager)
    }

    @Test
    fun `shutting the environment down ends the display session`() {
        // The state MainActivity.onDestroy finds after a Recents "Clear all": the session is still
        // marked alive because exit() never ran.
        SteamService.keepAlive = true

        PluviaApp.shutdownEnvironment()

        assertEquals(1, stops)
        assertFalse(SteamService.keepAlive)
    }

    @Test
    fun `a display session that fails to stop does not stop the rest of the teardown`() {
        SteamService.keepAlive = true
        PluviaApp.stopDisplaySession = { throw UnsatisfiedLinkError("no gamenative_drm") }

        PluviaApp.shutdownEnvironment()

        assertFalse(SteamService.keepAlive)
    }
}
