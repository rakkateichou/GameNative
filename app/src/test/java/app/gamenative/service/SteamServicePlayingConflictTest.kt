package app.gamenative.service

import app.gamenative.data.GameProcessInfo
import `in`.dragonbra.javasteam.steam.handlers.steamuser.SteamUser
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Another device of the account plays a game while one runs here. Nothing may announce the game here again on
 * its own (a reconnect, a resume, the window coming back), or Steam hands the playing session back and the other
 * device's game is logged off; with the reconnects that was a loop every few seconds. The game is announced
 * again once Steam says the other session stopped or was kicked.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SteamServicePlayingConflictTest {
    private val game = GameProcessInfo(appId = 220, processes = emptyList())
    private val scheduler = TestCoroutineScheduler()
    private val scope = CoroutineScope(StandardTestDispatcher(scheduler))
    private val handlingConflict = AtomicBoolean(false)
    private val playingBlocked = MutableStateFlow(false)
    private val steamUser = mockk<SteamUser>()
    private var previousService: SteamService? = null

    // The app ids Steam was told are being played, one list per notification
    private val notified = mutableListOf<List<Int>>()

    private fun SteamService.setField(name: String, value: Any) =
        SteamService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(this, value)

    @Before
    fun setUp() {
        previousService = SteamService.instance
        val service = mockk<SteamService>()
        service.setField("scope", scope)
        service.setField("_isHandlingConflict", handlingConflict)
        service.setField("_isPlayingBlocked", playingBlocked)
        service.setField("_steamUser", steamUser)
        SteamService.instance = service
        mockkObject(SteamService.Companion)
        coEvery { SteamService.notifyRunningProcesses(*anyVararg()) } coAnswers {
            notified += firstArg<Array<GameProcessInfo>>().map { it.appId }
        }
        ActiveGameRegistry.set(game)
    }

    @After
    fun tearDown() {
        SteamService.externalGame?.let { SteamService.onExternalGameStopped(it.appId) }
        // the external game's updates queue behind each other, so none may be left unrun for the next test
        scheduler.advanceUntilIdle()
        ActiveGameRegistry.clear()
        SteamService.clearSuspendedGameState()
        scope.cancel()
        unmockkObject(SteamService.Companion)
        SteamService.instance = previousService
    }

    /** What Steam's PlayingSessionState does when another session starts playing (LoggedInElsewhere too). */
    private fun anotherSessionPlays() {
        SteamService.updatePlayingBlocked(true)
        handlingConflict.set(true)
    }

    @Test
    fun `a logon announces the running game`() {
        SteamService.resendActiveGameAfterLogon()
        scheduler.advanceUntilIdle()

        assertEquals(listOf(listOf(220)), notified)
    }

    @Test
    fun `a logon while another session plays does not take the game back`() {
        anotherSessionPlays()

        repeat(3) { SteamService.resendActiveGameAfterLogon() }
        scheduler.advanceUntilIdle()

        assertEquals(emptyList<List<Int>>(), notified)
    }

    @Test
    fun `the game is announced again once the other session stops`() {
        anotherSessionPlays()
        SteamService.resendActiveGameAfterLogon()

        SteamService.updatePlayingBlocked(false)
        scheduler.advanceUntilIdle()

        assertEquals(listOf(listOf(220)), notified)
    }

    @Test
    fun `a conflict seen while nothing ran here does not silence later logons`() {
        ActiveGameRegistry.clear()
        anotherSessionPlays()
        SteamService.updatePlayingBlocked(false)
        assertFalse("the dialog's guard is cleared with no game here", handlingConflict.get())

        // later a game runs here and Steam reconnects
        ActiveGameRegistry.set(game)
        SteamService.resendActiveGameAfterLogon()
        scheduler.advanceUntilIdle()

        assertEquals(listOf(listOf(220)), notified)
    }

    @Test
    fun `play anyway announces the running game once the other session is kicked`() = runBlocking {
        anotherSessionPlays()
        // Steam answers the kick with a PlayingSessionState that is no longer blocked
        every { steamUser.kickPlayingSession(any()) } answers { SteamService.updatePlayingBlocked(false) }

        SteamService.clearPlayingConflict()
        val kicked = SteamService.kickPlayingSession(onlyGame = true)
        scheduler.advanceUntilIdle()

        assertTrue(kicked)
        assertEquals(listOf(listOf(220)), notified)
    }

    @Test
    fun `play anyway without an answer from Steam still plays here`() = runBlocking {
        anotherSessionPlays()
        every { steamUser.kickPlayingSession(any()) } answers { }

        SteamService.clearPlayingConflict()
        val kicked = SteamService.kickPlayingSession(onlyGame = true)
        scheduler.advanceUntilIdle()

        assertFalse(kicked)
        assertFalse("the game isn't held back any longer", playingBlocked.value)
        assertEquals(listOf(listOf(220)), notified)
    }

    @Test
    fun `resuming while another session plays waits for it`() {
        SteamService.onGameProcessesSuspended()
        scheduler.advanceTimeBy(60_000)
        scheduler.runCurrent()
        assertEquals("the long suspension stopped the playtime", listOf(emptyList<Int>()), notified)

        anotherSessionPlays()
        SteamService.onGameProcessesResumed()
        scheduler.advanceUntilIdle()
        assertEquals(listOf(emptyList<Int>()), notified)

        SteamService.updatePlayingBlocked(false)
        scheduler.advanceUntilIdle()
        assertEquals(listOf(emptyList(), listOf(220)), notified)
    }

    @Test
    fun `an external game coming back to the front waits for the other session`() {
        ActiveGameRegistry.clear()
        SteamService.onExternalGameStarted(appId = 400, screenOn = true)
        scheduler.advanceUntilIdle()
        anotherSessionPlays()

        SteamService.onExternalGameInFront(false)
        SteamService.onExternalGameInFront(true)
        scheduler.advanceUntilIdle()
        assertEquals(listOf(listOf(400), emptyList()), notified)

        SteamService.updatePlayingBlocked(false)
        scheduler.advanceUntilIdle()
        assertEquals(listOf(listOf(400), emptyList(), listOf(400)), notified)
    }
}
