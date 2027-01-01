package app.gamenative.sync

import android.app.Application
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import app.gamenative.PrefManager
import app.gamenative.data.SteamFriend
import app.gamenative.ui.data.Achievement
import `in`.dragonbra.javasteam.enums.EPersonaState
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SteamFriendsProviderTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()

    private fun install(name: String, certificate: String) {
        val signing = SigningInfo()
        shadowOf(signing).setSignatures(arrayOf(Signature(certificate)))
        shadowOf(app.packageManager).installPackage(PackageInfo().apply { packageName = name; signingInfo = signing })
    }

    /** The number is saved in the background, so it can be a moment before it is there. */
    private fun account(number: Int) {
        PrefManager.steamUserAccountId = number
        val end = System.nanoTime() + 10_000_000_000
        while (PrefManager.steamUserAccountId != number) { check(System.nanoTime() < end) { "account $number isn't saved" }; Thread.sleep(5) }
    }
    @Before fun signedIn() {
        PrefManager.init(app)
        account(7)
        install("home", "0102")
        install("other", "0304")
    }

    @Test fun `only the app that was let in may ask, and only while it is the same app`() {
        assertFalse(FriendSharing.allowed(app, "home"))
        FriendSharing.allow(app, "home")
        assertTrue(FriendSharing.allowed(app, "home"))
        assertFalse(FriendSharing.allowed(app, "other"))
        assertFalse(FriendSharing.allowed(app, null))
        install("home", "0506")
        assertFalse("somebody else's app of that name", FriendSharing.allowed(app, "home"))
    }

    @Test fun `another account on Steam shares nothing until it is asked`() {
        FriendSharing.allow(app, "home")
        account(8)
        assertFalse(FriendSharing.allowed(app, "home"))
        account(7)
        FriendSharing.forget(app)
        assertFalse(FriendSharing.allowed(app, "home"))
    }

    @Test fun `a stranger hears that it is closed and nothing else`() {
        val provider = Robolectric.buildContentProvider(SteamFriendsProvider::class.java).create().get()
        for (method in listOf("friends", "state", "games", "newer", "update", "updating", "achievements", "talks", "talk", "write", "writes", "seen", "anything")) {
            val answer = provider.call(method, "online", null)!!
            assertTrue(method, answer.getBoolean("closed"))
            assertEquals(method, setOf("closed"), answer.keySet())
        }
    }

    @Test fun `friends are told with their picture, state and game`() {
        val hash = "ab".repeat(20)
        val all = JSONObject(FriendSharing.json(SteamFriend(name = "Me", state = EPersonaState.Invisible), mapOf(
            76561198000000001 to SteamFriend(avatarHash = hash, name = "One", state = EPersonaState.Snooze, gameName = "Portal"),
            76561198000000002 to SteamFriend(avatarHash = "0".repeat(40), name = "Two"))))
        assertEquals("invisible", all.getJSONObject("me").getString("state"))
        val (one, two) = all.getJSONArray("friends").let { it.getJSONObject(0) to it.getJSONObject(1) }
        assertEquals("76561198000000001", one.getString("id"))
        assertEquals("away", one.getString("state"))
        assertEquals("Portal", one.getString("game"))
        assertTrue(one.getString("face").endsWith("/ab/${hash}_full.jpg"))
        assertEquals("offline", two.getString("state"))
        assertEquals("no picture of their own", "", two.getString("face"))
    }

    @Test fun `achievements are told with their day, and hidden ones only counted`() {
        fun one(name: String, won: Boolean, time: Int = 0, hidden: Boolean = false, at: Float? = null, goal: Float? = null) =
            Achievement(name, name, won, "How to get $name", time, hidden, "color/$name", "gray/$name", at, goal)
        val told = JSONObject(FriendSharing.json(listOf(one("First", true, 1_700_000_000), one("Far", false, at = 45f, goal = 100f), one("Ending", false, hidden = true), one("Secret", true, 1_700_000_100, hidden = true))))
        assertEquals(2, told.getInt("won"))
        assertEquals(4, told.getInt("of"))
        assertEquals(1, told.getInt("hidden"))
        val all = told.getJSONArray("all").let { a -> List(a.length()) { a.getJSONObject(it) } }
        assertEquals("the ending stays a secret", listOf("First", "Far", "Secret"), all.map { it.getString("name") })
        assertEquals(1_700_000_000_000, all[0].getLong("time"))
        assertEquals(listOf("color/First", "gray/Far", "color/Secret"), all.map { it.getString("icon") })
        assertEquals("the coloured one too: for some games there is no other", listOf("color/First", "color/Far", "color/Secret"), all.map { it.getString("color") })
        assertEquals(listOf(45L, 100L), listOf(all[1].getLong("at"), all[1].getLong("goal")))
        assertFalse(all[0].has("goal"))
    }

    @Test fun `downloads are told by how far they are`() {
        val told = org.json.JSONArray(FriendSharing.downloads(listOf(Triple(620, .25f, true), Triple(400, 1.4f, false))))
        assertEquals(listOf(620, 400), List(told.length()) { told.getJSONObject(it).getInt("id") })
        assertEquals(.25, told.getJSONObject(0).getDouble("share"), .001)
        assertEquals("never more than all of it", 1.0, told.getJSONObject(1).getDouble("share"), .001)
        assertEquals(listOf(true, false), List(told.length()) { told.getJSONObject(it).getBoolean("goes") })
    }
    @Test fun `every state that can be chosen is understood`() {
        for (word in listOf("online", "away", "busy", "invisible", "offline")) assertEquals(word, FriendSharing.word(FriendSharing.state(word)!!))
        assertNull(FriendSharing.state("anything"))
        assertNull(FriendSharing.state(null))
    }
}
