package app.gamenative.sync

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import app.gamenative.PrefManager
import app.gamenative.R
import app.gamenative.data.SteamFriend
import app.gamenative.service.SteamService
import app.gamenative.service.download.SteamDownloadMode
import app.gamenative.ui.data.Achievement
import app.gamenative.utils.SteamUtils
import app.gamenative.utils.getAvatarURL
import `in`.dragonbra.javasteam.enums.EPersonaState
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber

/**
 * Who is online on Steam and what they write, and the user's own achievements, for a home screen that the user lets in. It asks with [ask], and the user says yes to that one
 * app, which is remembered by its name and the certificate it is signed with, and for the signed-in account only.
 */
object FriendSharing {
    const val ask = "app.gamenative.SHARE_FRIENDS"

    private fun kept(context: Context) = context.getSharedPreferences("steam-friends-sharing", Context.MODE_PRIVATE)

    fun certificate(context: Context, app: String): String? = runCatching {
        val signing = context.packageManager.getPackageInfo(app, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo!!
        // An app signed by several is not one of these.
        val signer = (if (signing.hasMultipleSigners()) null else signing.apkContentsSigners.single())!!
        MessageDigest.getInstance("SHA-256").digest(signer.toByteArray()).joinToString("") { "%02x".format(it) }
    }.getOrNull()

    fun allow(context: Context, app: String) {
        kept(context).edit().putString("app", app).putString("certificate", certificate(context, app))
            .putInt("account", PrefManager.steamUserAccountId).commit()
    }
    fun forget(context: Context) { kept(context).edit().clear().commit() }

    fun allowed(context: Context, app: String?): Boolean = kept(context).run {
        app != null && app == getString("app", null) && PrefManager.steamUserAccountId != 0 && PrefManager.steamUserAccountId == getInt("account", 0) &&
            getString("certificate", null).let { it != null && it == certificate(context, app) }
    }

    /** As the home screen gets it. Somebody who plays is online whatever else Steam says. */
    fun json(me: SteamFriend, friends: Map<Long, SteamFriend>): String = JSONObject().put("me", json(0, me)).put("friends", JSONArray(friends.map { (id, friend) -> json(id, friend) })).toString()
    internal fun json(id: Long, friend: SteamFriend): JSONObject = JSONObject().put("id", "$id").put("name", friend.name).put("face", if (friend.avatarHash.all { it == '0' }) "" else friend.avatarHash.getAvatarURL())
        .put("state", word(friend.state)).put("game", friend.gameName)

    fun json(games: List<Pair<Int, String>>): String = JSONArray(games.map { (id, name) -> JSONObject().put("id", id).put("name", name) }).toString()

    /** How far the games are that are being downloaded, and whether each goes on. */
    fun downloads(all: List<Triple<Int, Float, Boolean>>): String = JSONArray(all.map { (id, share, goes) -> JSONObject().put("id", id).put("share", share.coerceIn(0f, 1f).toDouble()).put("goes", goes) }).toString()

    /** The user's achievements in a game. Steam keeps the words of a hidden one back until it is earned, so it only counts here. */
    fun json(achievements: Collection<Achievement>): String = JSONObject().put("won", achievements.count { it.isUnlocked }).put("of", achievements.size)
        .put("hidden", achievements.count { it.hidden && !it.isUnlocked })
        .put("all", JSONArray(achievements.filter { it.isUnlocked || !it.hidden }.map { a ->
            JSONObject().put("name", a.displayName).put("about", a.description).put("won", a.isUnlocked).put("time", a.unlockTimestamp * 1000L)
                .put("icon", if (a.isUnlocked) a.icon else a.iconGray ?: a.icon).put("color", a.icon).apply {
                    if (a.hasProgress && !a.isUnlocked) put("at", (a.progressCurrent ?: 0f).toLong()).put("goal", a.progressMax!!.toLong())
                }
        })).toString()

    fun word(state: EPersonaState) = when (state) {
        EPersonaState.Offline -> "offline"
        EPersonaState.Busy -> "busy"
        EPersonaState.Away, EPersonaState.Snooze -> "away"
        EPersonaState.Invisible -> "invisible"
        else -> "online"
    }
    fun state(word: String?): EPersonaState? = when (word) {
        "offline" -> EPersonaState.Offline
        "busy" -> EPersonaState.Busy
        "away" -> EPersonaState.Away
        "invisible" -> EPersonaState.Invisible
        "online" -> EPersonaState.Online
        else -> null
    }
}

class SteamFriendsAccessActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = callingPackage
        val name = app?.let { runCatching { packageManager.run { getApplicationLabel(getApplicationInfo(it, 0)) } }.getOrNull() }
        if (name == null || FriendSharing.certificate(this, app) == null) { finish(); return }
        val dialog = AlertDialog.Builder(this).setTitle(getString(R.string.steam_friends_sharing, name)).setOnCancelListener { finish() }
        if (!SteamUtils.hasStoredCredentials() || PrefManager.steamUserAccountId == 0) {
            dialog.setMessage(R.string.steam_library_sign_in).setPositiveButton(android.R.string.ok) { _, _ -> finish() }
        } else {
            dialog.setMessage(getString(R.string.steam_friends_consent, name)).setPositiveButton(R.string.steam_friends_share) { _, _ ->
                FriendSharing.allow(this, app)
                setResult(RESULT_OK)
                finish()
            }.setNegativeButton(android.R.string.cancel) { _, _ -> finish() }
            if (FriendSharing.allowed(this, app)) dialog.setNeutralButton(R.string.steam_library_disconnect) { _, _ ->
                FriendSharing.forget(this)
                finish()
            }
        }
        dialog.show()
    }
}

/** Answers only the app the user let in. To anybody else it says that it is closed, and nothing about the account. */
class SteamFriendsProvider : ContentProvider() {
    // As in SteamLibraryProvider: this can be what starts the process, before PluviaApp.onCreate.
    override fun onCreate(): Boolean {
        PrefManager.init(requireNotNull(context))
        return true
    }
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val context = requireNotNull(context)
        if (!FriendSharing.allowed(context, callingPackage) || !SteamUtils.hasStoredCredentials()) return Bundle().apply { putBoolean("closed", true) }
        return when (method) {
            "friends" -> Bundle().apply {
                putBoolean("connecting", !SteamService.watchFriends(context))
                putString("json", FriendSharing.json(SteamService.meForFriends(), SteamService.friendsNow()))
            }
            "state" -> Bundle().apply {
                val state = FriendSharing.state(arg)
                putBoolean("done", state != null && SteamService.isLoggedIn && runBlocking { runCatching { SteamService.setPersonaState(state) }.isSuccess })
            }
            // The talks with friends. With these, the argument is JSON: {"friend": "7656…", …}.
            "talks" -> Bundle().apply {
                val connected = SteamService.watchFriends(context)
                putBoolean("connecting", !connected)
                putString("json", asked { me -> if (connected) SteamTalks.all(me, SteamService.friendsNow()) else null })
            }
            "talk", "write", "writes", "seen" -> Bundle().apply {
                val with = runCatching { JSONObject(arg.orEmpty()) }.getOrNull() ?: return null
                val friend = with.optString("friend").toLongOrNull()?.takeIf { it in SteamService.friendsNow() } ?: return this
                putString("json", asked { me ->
                    when (method) {
                        "talk" -> SteamTalks.one(me, friend, with.optLong("time"), with.optInt("ordinal"))
                        "write" -> with.optString("text").trim().takeIf { it.isNotEmpty() }?.let { SteamTalks.write(friend, it) }
                        "writes" -> { SteamTalks.writes(friend); null }
                        else -> { SteamTalks.seen(friend, with.optLong("time")); null }
                    }
                })
            }
            // The argument is the game's number on Steam.
            "achievements" -> Bundle().apply {
                val game = arg?.toIntOrNull() ?: return null
                SteamService.watchFriends(context)
                putBoolean("connecting", !SteamService.isLoggedIn)
                if (SteamService.isLoggedIn) putString("json", runBlocking { SteamService.fetchAchievementsForDisplay(game) }?.let(FriendSharing::json))
            }
            "games" -> Bundle().apply { putString("json", FriendSharing.json(RetroStore.installed(context))) }
            "newer" -> if (!SteamService.isLoggedIn) null else Bundle().apply {
                putString("json", FriendSharing.json(runBlocking { SteamService.gamesToUpdate(RetroStore.installed(context)) }))
            }
            // Moves an installed game to the version Steam has now, as its menu's "Update" does. Only one that has an update.
            "update" -> Bundle().apply {
                val game = arg?.toIntOrNull()?.takeIf { id -> RetroStore.installed(context).any { it.first == id } } ?: return null
                putBoolean("done", SteamService.isLoggedIn && runBlocking { runCatching {
                    SteamService.getAppDownloadInfo(game)?.isActive() == true || SteamService.isUpdatePending(game) && SteamService.downloadApp(game, SteamDownloadMode.UPDATE) != null
                }.getOrDefault(false) })
            }
            "updating" -> Bundle().apply {
                val here = RetroStore.installed(context).map { it.first }.toSet()
                putString("json", FriendSharing.downloads(SteamService.getActiveDownloads().filterKeys { it in here }.map { (id, info) -> Triple(id, info.getProgress(), info.isActive()) }))
            }
            else -> null
        }
    }
    /** Null when Steam doesn't answer. */
    private fun asked(what: suspend (me: Long) -> String?): String? = SteamService.userSteamId?.convertToUInt64()?.let { me ->
        runBlocking { runCatching { withTimeout(20_000) { what(me) } }.onFailure { Timber.w("Steam talks: ${it.javaClass.simpleName}") }.getOrNull() }
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
}
