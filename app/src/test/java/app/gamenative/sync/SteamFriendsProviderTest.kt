package app.gamenative.sync

import android.app.Application
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import app.gamenative.PrefManager
import app.gamenative.data.SteamFriend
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

    @Before fun signedIn() {
        PrefManager.init(app)
        PrefManager.steamUserAccountId = 7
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
        PrefManager.steamUserAccountId = 8
        assertFalse(FriendSharing.allowed(app, "home"))
        PrefManager.steamUserAccountId = 7
        FriendSharing.forget(app)
        assertFalse(FriendSharing.allowed(app, "home"))
    }

    @Test fun `a stranger hears that it is closed and nothing else`() {
        val provider = Robolectric.buildContentProvider(SteamFriendsProvider::class.java).create().get()
        for (method in listOf("friends", "state", "games", "newer", "talks", "talk", "write", "writes", "seen", "anything")) {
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

    @Test fun `every state that can be chosen is understood`() {
        for (word in listOf("online", "away", "busy", "invisible", "offline")) assertEquals(word, FriendSharing.word(FriendSharing.state(word)!!))
        assertNull(FriendSharing.state("anything"))
        assertNull(FriendSharing.state(null))
    }
}
