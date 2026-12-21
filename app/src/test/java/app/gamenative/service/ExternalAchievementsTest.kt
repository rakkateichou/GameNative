package app.gamenative.service

import app.gamenative.ui.util.AchievementNotification
import com.google.protobuf.ByteString
import `in`.dragonbra.javasteam.enums.EResult
import `in`.dragonbra.javasteam.steam.handlers.steamuserstats.AchievementBlocks
import `in`.dragonbra.javasteam.steam.handlers.steamuserstats.Stats
import `in`.dragonbra.javasteam.steam.handlers.steamuserstats.callback.UserStatsCallback
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ExternalAchievementsTest {
    private val cult = 1313140
    private val resetAt = 1714000002L
    private lateinit var dir: File

    // Steam: block 1 holds FIRST (earned), RESET (earned once, then reset), NEW; block 2 holds LAST
    private val bits = mutableMapOf(1 to 0b001)
    private val places = mapOf("FIRST" to (1 to 0), "RESET" to (1 to 1), "NEW" to (1 to 2), "LAST" to (2 to 0))

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("external-achievements").toFile()
        mockkObject(SteamService.Companion)
        every { SteamService.isLoggedIn } returns true
        coEvery { SteamService.fetchUserStatsForApp(cult) } answers { steam() }
    }

    @After
    fun tearDown() {
        unmockkObject(SteamService.Companion)
        dir.deleteRecursively()
    }

    private fun steam(answer: EResult = EResult.OK): UserStatsCallback {
        val stats = bits.map { (id, value) -> Stats(statId = id, statValue = value) }
        return mockk<UserStatsCallback>(relaxed = true).also {
            every { it.result } returns answer
            every { it.schema } returns ByteString.copyFrom(schema())
            every { it.stats } returns stats
            every { it.achievementBlocks } returns
                listOf(AchievementBlocks(achievementId = 1, unlockTime = listOf(1714000001, resetAt.toInt(), 0)))
        }
    }

    /** Steam takes what it is given, except the names in [refused]. */
    private fun steamStores(refused: Set<String> = emptySet()) {
        coEvery { SteamService.storeAchievementUnlocks(cult, any(), any(), any()) } coAnswers {
            val mapping = JSONObject(File(secondArg<String>(), "achievement_name_to_block.json").readText())
            for (name in thirdArg<Map<String, Long>>().keys - refused) {
                val place = mapping.getJSONArray(name)
                bits[place.getInt(0)] = (bits[place.getInt(0)] ?: 0) or (1 shl place.getInt(1))
            }
            Result.success(Unit)
        }
    }

    private fun unlocked(vararg lines: String) = File(dir, ExternalAchievements.UNLOCKS).writeText(lines.joinToString("\n") + "\n")

    @Test
    fun `new unlocks go to Steam, and Steam's list comes back`() = runTest {
        steamStores()
        unlocked("NEW 1800000000", "LAST 1800000001")

        assertEquals(listOf("OK 2 0", "FIRST", "LAST", "NEW"), ExternalAchievements.sync(cult, dir))
        assertEquals(mapOf(1 to 0b101, 2 to 0b001), bits.toMap())
        assertEquals("nothing is left behind", listOf(ExternalAchievements.UNLOCKS), dir.list()!!.toList())
    }

    @Test
    fun `without unlocks Steam is only asked`() = runTest {
        assertEquals(listOf("OK 0 0", "FIRST"), ExternalAchievements.sync(cult, dir))

        unlocked("", "FIRST 1800000000")
        assertEquals(listOf("OK 0 0", "FIRST"), ExternalAchievements.sync(cult, dir))
        coVerify(exactly = 0) { SteamService.storeAchievementUnlocks(any(), any(), any(), any()) }
    }

    @Test
    fun `an unlock from before a reset on Steam stays reset, one earned again counts`() = runTest {
        steamStores()
        unlocked("RESET $resetAt", "NEW")
        assertEquals("a name without a time is new unless it was reset", "OK 1 0", ExternalAchievements.sync(cult, dir).first())
        assertEquals(0b101, bits[1])

        unlocked("RESET ${resetAt + 1}")
        assertEquals(listOf("OK 1 0", "FIRST", "NEW", "RESET"), ExternalAchievements.sync(cult, dir))
    }

    @Test
    fun `names Steam doesn't know are counted, not sent`() = runTest {
        steamStores()
        unlocked("platinum 1800000000", "NEW 1800000000")

        assertEquals(listOf("OK 1 1", "FIRST", "NEW"), ExternalAchievements.sync(cult, dir))
    }

    @Test
    fun `what Steam doesn't take is not reported as unlocked`() = runTest {
        steamStores(refused = setOf("LAST"))
        unlocked("NEW 1800000000", "LAST 1800000000")
        assertEquals(listOf("Failed 1 0", "FIRST", "NEW"), ExternalAchievements.sync(cult, dir))

        coEvery { SteamService.storeAchievementUnlocks(cult, any(), any(), any()) } coAnswers { Result.failure(IllegalStateException("no")) }
        assertEquals(listOf(ExternalAchievements.FAILED), ExternalAchievements.sync(cult, dir))
    }

    @Test
    fun `no logon or no answer is said, not guessed`() = runTest {
        unlocked("NEW 1800000000")
        coEvery { SteamService.fetchUserStatsForApp(cult) } answers { steam(EResult.Fail) }
        assertEquals(listOf(ExternalAchievements.FAILED), ExternalAchievements.sync(cult, dir))
        coEvery { SteamService.fetchUserStatsForApp(cult) } returns null
        assertEquals(listOf(ExternalAchievements.FAILED), ExternalAchievements.sync(cult, dir))

        every { SteamService.isLoggedIn } returns false
        assertEquals(listOf(ExternalAchievements.OFFLINE), ExternalAchievements.sync(cult, dir, logonWaitMs = 1_000L))
        coVerify(exactly = 0) { SteamService.storeAchievementUnlocks(any(), any(), any(), any()) }
    }

    @Test
    fun `the result file is written even when something breaks`() = runTest {
        val result = File(dir, ExternalAchievements.RESULT)
        SteamService.syncExternalAchievements(cult, dir)
        assertEquals("OK 0 0\nFIRST\n", result.readText())

        result.delete() // as the service does when it is asked
        coEvery { SteamService.fetchUserStatsForApp(cult) } throws IllegalStateException("broken")
        SteamService.syncExternalAchievements(cult, dir)
        assertEquals("${ExternalAchievements.FAILED}\n", result.readText())
    }

    private val now = 1800000600L
    private val announced = mutableListOf<AchievementNotification>()
    private suspend fun syncAnnouncing() = ExternalAchievements.sync(cult, dir, nowS = { now }, announce = { announced += it })

    @Test
    fun `a recent unlock Steam takes pops up with its name and icon`() = runTest {
        steamStores()
        unlocked("LAST ${now - 5}", "NEW ${now - 30}")

        assertEquals("OK 2 0", syncAnnouncing().first())
        assertEquals(
            "oldest first; English name and the icon under the app, else the name as it stands",
            listOf(
                AchievementNotification("Brand new", "https://steamcdn-a.akamaihd.net/steamcommunity/public/images/apps/$cult/new.jpg"),
                AchievementNotification("The last", null),
            ),
            announced,
        )
    }

    @Test
    fun `catch-ups, refusals and what Steam had don't pop up`() = runTest {
        steamStores(refused = setOf("LAST"))
        unlocked("FIRST ${now - 5}", "NEW ${now - ExternalAchievements.POPUP_WITHIN_S - 1}", "LAST ${now - 5}")
        assertEquals("Failed 1 0", syncAnnouncing().first())
        assertEquals("NEW went to Steam, but from an old session", emptyList<AchievementNotification>(), announced)

        steamStores()
        unlocked("LAST 0")
        assertEquals("OK 1 0", syncAnnouncing().first())
        assertEquals("a port's list from before it had times", emptyList<AchievementNotification>(), announced)
    }

    @Test
    fun `which unlocks pop up`() {
        val unlocks = mapOf("a" to now - 20, "b" to now - 700, "c" to now + 30, "d" to 0L, "e" to now - 10)
        assertEquals(listOf("a", "e", "c"), ExternalAchievements.popups(listOf("a", "b", "c", "d", "e", "f"), unlocks, now))
        assertEquals("a clock far ahead is no recent unlock", emptyList<String>(), ExternalAchievements.popups(listOf("a"), mapOf("a" to now + 600), now))
    }

    @Test
    fun `a preview shows the popup and unlocks nothing`() = runTest {
        steamStores()
        assertEquals(listOf("Preview 0 0"), ExternalAchievements.preview(cult, "NEW") { announced += it })
        assertEquals(listOf(AchievementNotification("Brand new", "https://steamcdn-a.akamaihd.net/steamcommunity/public/images/apps/$cult/new.jpg")), announced)

        assertEquals(listOf("Unknown 0 1"), ExternalAchievements.preview(cult, "platinum") { announced += it })
        assertEquals(1, announced.size)
        coVerify(exactly = 0) { SteamService.storeAchievementUnlocks(any(), any(), any(), any()) }
        assertEquals(mapOf(1 to 0b001), bits.toMap())

        every { SteamService.isLoggedIn } returns false
        assertEquals(listOf(ExternalAchievements.OFFLINE), ExternalAchievements.preview(cult, "NEW", logonWaitMs = 1_000L) { announced += it })
    }

    @Test
    fun `names and icons are read from the schema`() {
        val shown = ExternalAchievements.shown(schema())
        assertEquals(ExternalAchievements.Shown("Brand new", "new.jpg"), shown["NEW"])
        assertEquals(ExternalAchievements.Shown("The last", null), shown["LAST"])
        assertEquals("no display: its name on Steam", ExternalAchievements.Shown("FIRST", null), shown["FIRST"])
        assertEquals(setOf("FIRST", "RESET", "NEW", "LAST"), shown.keys)
    }

    @Test
    fun `places are read from the schema, other stats left out`() {
        assertEquals(places, ExternalAchievements.blockBits(schema()))
        assertTrue(ExternalAchievements.blockBits(ByteArray(0)).isEmpty())
    }

    /** Steam's binary schema: {app: {stats: {id: {type, bits: {bit: {name, display}}}}}}, with one plain number among them. */
    private fun schema(): ByteArray {
        val out = ByteArrayOutputStream()
        fun text(s: String) { out.write(s.toByteArray()); out.write(0) }
        fun section(key: String, body: () -> Unit) { out.write(0); text(key); body(); out.write(8) }
        fun string(key: String, value: String) { out.write(1); text(key); text(value) }
        section("$cult") {
            section("stats") {
                for (block in listOf(1, 2)) {
                    section("$block") {
                        string("type", "4")
                        section("bits") {
                            places.filterValues { it.first == block }.forEach { (name, place) ->
                                section("${place.second}") {
                                    string("name", name)
                                    when (name) {
                                        "NEW" -> section("display") {
                                            section("name") { string("french", "Tout neuf"); string("english", "Brand new") }
                                            string("icon", "new.jpg")
                                        }
                                        "LAST" -> section("display") { string("name", "The last") }
                                    }
                                }
                            }
                        }
                    }
                }
                section("3") { string("type", "1"); string("name", "kills") }
            }
        }
        return out.toByteArray()
    }
}
