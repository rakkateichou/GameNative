package app.gamenative.sync

import app.gamenative.data.SteamFriend
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class SteamTalksTest {
    private val one = 76561198000000001
    private val two = 76561198000000002
    private val friends = mapOf(one to SteamFriend(name = "One"), two to SteamFriend(name = "Two"))
    private fun shown(now: Long = 1_000_000) = JSONObject(SteamTalks.json(friends, now)).getJSONArray("talks").let { a -> List(a.length()) { a.getJSONObject(it) } }
    private fun says(friend: Long, text: String, time: Long, mine: Boolean = false, kind: Int = 1) = SteamTalks.heard(friend, kind, text, time, 0, mine, now = 1_000_000)

    @Before fun nothing() = SteamTalks.clear()

    @Test fun `the newest talk is first, with its last words`() {
        SteamTalks.listed(one, 100, 100, 0)
        SteamTalks.listed(two, 90, 80, 2)
        assertTrue("not known yet", shown()[0].isNull("last"))
        SteamTalks.last(one, SteamTalks.Line(100, 0, true, "see you"))
        assertEquals(listOf("One", "Two"), shown().map { it.getString("name") })
        assertEquals("see you", shown()[0].getJSONObject("last").getString("text"))
        says(two, "hey", 110)
        assertEquals(listOf("Two" to 3, "One" to 0), shown().map { it.getString("name") to it.getInt("unread") })
        // Steam's list again, without the words: those that are known stay.
        SteamTalks.listed(two, 110, 80, 3)
        assertEquals("hey", shown()[0].getJSONObject("last").getString("text"))
        SteamTalks.listed(two, 120, 80, 4)
        assertTrue("there is a newer one than what is known", shown()[0].isNull("last"))
    }

    @Test fun `what was read or answered elsewhere isn't new any more`() {
        says(one, "a", 100); says(one, "b", 101)
        assertEquals(2, shown()[0].getInt("unread"))
        SteamTalks.read(one, 100)
        assertEquals("one came after that", 2, shown()[0].getInt("unread"))
        SteamTalks.read(one, 101)
        assertEquals(0, shown()[0].getInt("unread"))
        says(one, "c", 102); says(one, "on my way", 103, mine = true)
        assertEquals(0 to 103L, shown()[0].let { it.getInt("unread") to it.getLong("seen") })
    }

    @Test fun `writing is told for a moment and is no message`() {
        says(one, "a", 100)
        assertTrue(says(one, "", 101, kind = 2))
        assertFalse("the user's own, on another device", says(one, "", 101, mine = true, kind = 2))
        assertTrue(shown()[0].getBoolean("writes"))
        assertFalse(shown(1_011_000)[0].getBoolean("writes"))
        assertEquals(1, shown()[0].getInt("unread"))
        says(one, "b", 102)
        assertFalse(shown()[0].getBoolean("writes"))
        assertFalse("an invitation isn't shown", says(one, "", 103, kind = 3))
    }

    @Test fun `who is no friend isn't shown, and a friend without a talk can be written to`() {
        says(76561198000000009, "buy this", 100)
        says(one, "a", 100)
        assertEquals(listOf("One"), shown().map { it.getString("name") })
        assertEquals("Two", JSONObject(SteamTalks.json(friends)).getJSONArray("friends").getJSONObject(0).getString("name"))
    }
}
