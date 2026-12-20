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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Another device of the account starts a game while one runs here: Steam logs this session off with
 * LoggedInElsewhere and GameNative asks Play anyway / Cancel. The reconnects meanwhile must not announce the
 * running game again, or Steam hands the playing session back here and logs the other device's game off, every
 * few seconds, until the dialog is answered.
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
        ActiveGameRegistry.clear()
        SteamService.clearSuspendedGameState()
        scope.cancel()
        unmockkObject(SteamService.Companion)
        SteamService.instance = previousService
    }

    @Test
    fun `a logon announces the running game`() {
        SteamService.resendActiveGameAfterLogon()
        scheduler.advanceUntilIdle()

        assertEquals(listOf(listOf(220)), notified)
    }

    @Test
    fun `a logon while another session plays does not take the game back`() {
        handlingConflict.set(true)
        playingBlocked.value = true

        repeat(3) { SteamService.resendActiveGameAfterLogon() }
        scheduler.advanceUntilIdle()

        assertEquals(emptyList<List<Int>>(), notified)
    }

    @Test
    fun `play anyway announces the running game once the other session is kicked`() = runBlocking {
        handlingConflict.set(true)
        playingBlocked.value = true
        // Steam answers the kick with a PlayingSessionState that is no longer blocked
        every { steamUser.kickPlayingSession(any()) } answers { playingBlocked.value = false }

        SteamService.clearPlayingConflict()
        val kicked = SteamService.kickPlayingSession(onlyGame = true)

        assertTrue(kicked)
        assertEquals(listOf(listOf(220)), notified)
    }
}
