package app.gamenative.service

import app.gamenative.data.GameProcessInfo
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SteamServiceExternalGameTest {
    private val gpk = 937940
    private val factorio = 427520
    private val scheduler = TestCoroutineScheduler()
    private val scope = CoroutineScope(StandardTestDispatcher(scheduler))
    private var previousService: SteamService? = null

    // The app ids Steam was told are being played, one list per notification
    private val notified = mutableListOf<List<Int>>()

    @Before
    fun setUp() {
        previousService = SteamService.instance
        val service = mockk<SteamService>()
        SteamService::class.java.getDeclaredField("scope").apply { isAccessible = true }.set(service, scope)
        SteamService.instance = service
        mockkObject(SteamService.Companion)
        coEvery { SteamService.notifyRunningProcesses(*anyVararg()) } coAnswers {
            notified += firstArg<Array<GameProcessInfo>>().map { it.appId }
        }
    }

    @After
    fun tearDown() {
        SteamService.externalGame?.let { SteamService.onExternalGameStopped(it.appId) }
        scheduler.advanceUntilIdle()
        ActiveGameRegistry.clear()
        SteamService.clearSuspendedGameState()
        scope.cancel()
        unmockkObject(SteamService.Companion)
        SteamService.instance = previousService
    }

    @Test
    fun `a started game is announced`() {
        SteamService.onExternalGameStarted(gpk, screenOn = true)
        scheduler.advanceUntilIdle()

        assertEquals(listOf(listOf(gpk)), notified)
        // A Steam reconnect re-sends what the registry holds
        assertEquals(gpk, ActiveGameRegistry.get()?.appId)
        // GameNative's process stands in for the game's, as Steam expects one
        val process = SteamService.externalGame!!.processes.single()
        assertEquals(android.os.Process.myPid(), process.processId)
        assertEquals(true, process.parentIsSteam)
    }

    @Test
    fun `stopping tells Steam nothing is played`() {
        SteamService.onExternalGameStarted(gpk, screenOn = true)
        SteamService.onExternalGameStopped(gpk)
        scheduler.advanceUntilIdle()

        assertEquals(listOf(listOf(gpk), emptyList()), notified)
        assertNull(ActiveGameRegistry.get())
        assertNull(SteamService.externalGame)
    }

    @Test
    fun `the lid closing snoozes the game until it opens`() {
        SteamService.onExternalGameStarted(factorio, screenOn = true)
        SteamService.onExternalGameScreen(screenOn = false)
        scheduler.advanceUntilIdle()
        assertEquals(listOf(listOf(factorio), emptyList()), notified)
        assertNull(ActiveGameRegistry.get()) // so a reconnect while snoozed doesn't announce it

        SteamService.onExternalGameScreen(screenOn = true)
        scheduler.advanceUntilIdle()
        assertEquals(listOf(listOf(factorio), emptyList(), listOf(factorio)), notified)
        assertEquals(factorio, ActiveGameRegistry.get()?.appId)
    }

    @Test
    fun `repeated screen events send nothing new`() {
        SteamService.onExternalGameStarted(gpk, screenOn = true)
        SteamService.onExternalGameScreen(screenOn = true)
        SteamService.onExternalGameScreen(screenOn = false)
        SteamService.onExternalGameScreen(screenOn = false)
        scheduler.advanceUntilIdle()

        assertEquals(listOf(listOf(gpk), emptyList()), notified)
    }

    @Test
    fun `a game started with the screen off waits for it`() {
        SteamService.onExternalGameStarted(gpk, screenOn = false)
        scheduler.advanceUntilIdle()
        assertEquals(emptyList<List<Int>>(), notified)

        SteamService.onExternalGameScreen(screenOn = true)
        scheduler.advanceUntilIdle()
        assertEquals(listOf(listOf(gpk)), notified)
    }

    @Test
    fun `stopping a different game changes nothing`() {
        SteamService.onExternalGameStarted(gpk, screenOn = true)
        SteamService.onExternalGameStopped(factorio)
        scheduler.advanceUntilIdle()

        assertEquals(listOf(listOf(gpk)), notified)
        assertEquals(gpk, SteamService.externalGame?.appId)
    }

    @Test
    fun `screen events without an external game do nothing`() {
        SteamService.onExternalGameScreen(screenOn = false)
        SteamService.onExternalGameScreen(screenOn = true)
        scheduler.advanceUntilIdle()

        assertEquals(emptyList<List<Int>>(), notified)
    }

    @Test
    fun `a stop while the screen is off still clears the game`() {
        SteamService.onExternalGameStarted(gpk, screenOn = true)
        SteamService.onExternalGameScreen(screenOn = false)
        SteamService.onExternalGameStopped(gpk)
        SteamService.onExternalGameScreen(screenOn = true)
        scheduler.advanceUntilIdle()

        assertEquals(listOf(listOf(gpk), emptyList(), emptyList()), notified)
        assertNull(ActiveGameRegistry.get())
    }

    @Test
    fun `leaving the game's window snoozes it until it's back in front`() {
        SteamService.onExternalGameStarted(gpk, screenOn = true)
        SteamService.onExternalGameInFront(false)
        scheduler.advanceUntilIdle()
        assertEquals(listOf(listOf(gpk), emptyList()), notified)
        assertNull(ActiveGameRegistry.get())

        SteamService.onExternalGameInFront(true)
        scheduler.advanceUntilIdle()
        assertEquals(listOf(listOf(gpk), emptyList(), listOf(gpk)), notified)
        assertEquals(gpk, ActiveGameRegistry.get()?.appId)
    }

    @Test
    fun `the game counts again only with the screen on and its window in front`() {
        SteamService.onExternalGameStarted(gpk, screenOn = true)
        SteamService.onExternalGameInFront(false)
        SteamService.onExternalGameScreen(screenOn = false) // the lid closed over the home screen
        SteamService.onExternalGameScreen(screenOn = true) // opened: still the home screen
        scheduler.advanceUntilIdle()
        assertEquals(listOf(listOf(gpk), emptyList()), notified)

        SteamService.onExternalGameScreen(screenOn = false)
        SteamService.onExternalGameInFront(true) // back to the game, as the screen goes off
        scheduler.advanceUntilIdle()
        assertEquals(listOf(listOf(gpk), emptyList()), notified)

        SteamService.onExternalGameScreen(screenOn = true)
        scheduler.advanceUntilIdle()
        assertEquals(listOf(listOf(gpk), emptyList(), listOf(gpk)), notified)
    }

    @Test
    fun `a new start counts the window in front again`() {
        SteamService.onExternalGameStarted(gpk, screenOn = true)
        SteamService.onExternalGameInFront(false)
        SteamService.onExternalGameStarted(gpk, screenOn = true) // the tile again: the launcher brings the game up
        scheduler.advanceUntilIdle()
        assertEquals(listOf(listOf(gpk), emptyList(), listOf(gpk)), notified)
    }

    @Test
    fun `the window's own usage events say whether it's in front`() {
        val x11 = "com.termux.x11"
        val resumed = android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED
        val paused = android.app.usage.UsageEvents.Event.ACTIVITY_PAUSED
        val stopped = android.app.usage.UsageEvents.Event.ACTIVITY_STOPPED
        // pressed Home: the game's window paused and stopped, Cocoon resumed
        assertEquals(false, SteamService.windowInFrontAfter(listOf(paused to x11, stopped to x11, resumed to "rip.moth.cocoonshell"), x11, true))
        // back to it
        assertEquals(true, SteamService.windowInFrontAfter(listOf(paused to "rip.moth.cocoonshell", resumed to x11), x11, false))
        // other apps coming and going (the panel on the other screen) change nothing
        assertEquals(true, SteamService.windowInFrontAfter(listOf(resumed to "thor.guide.gpk", paused to "thor.guide.gpk"), x11, true))
        assertEquals(false, SteamService.windowInFrontAfter(emptyList(), x11, false))
        // the last word counts
        assertEquals(true, SteamService.windowInFrontAfter(listOf(paused to x11, resumed to x11), x11, false))
    }
}
