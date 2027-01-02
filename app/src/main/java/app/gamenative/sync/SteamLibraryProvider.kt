package app.gamenative.sync

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import app.gamenative.PrefManager
import app.gamenative.R
import app.gamenative.utils.SteamUtils
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.MutableStateFlow

/** Only the calling frontend that the user approves receives a persistable, read-only URI grant. */
object RetroStore {
    val library: Uri = Uri.parse("content://app.gamenative.steam-library/games")
    /** Who may ask: Retro Store by itself, and Marquee, which has it inside. */
    val frontends = setOf("dev.marquee.app", "io.github.rakkateichou.retrostore")
    const val installAction = "app.gamenative.INSTALL_STEAM_GAME"
    val pendingInstall = MutableStateFlow<Int?>(null)

    fun account(context: Context) = context.getSharedPreferences("steam-library-sharing", Context.MODE_PRIVATE)
    fun connected(context: Context): Boolean = SteamUtils.hasStoredCredentials() &&
        PrefManager.steamUserAccountId != 0 && account(context).getInt("account", 0) == PrefManager.steamUserAccountId

    fun changed(context: Context) {
        for (frontend in frontends) context.sendBroadcast(Intent("app.gamenative.STEAM_LIBRARY_CHANGED").setComponent(
            ComponentName(frontend, "com.santiifm.milou.store.steam.SteamLibraryReceiver")))
    }

    fun games(context: Context, appId: Int = 0): Cursor {
        if (!connected(context)) return MatrixCursor(arrayOf("appId", "name", "installed", "releaseYear"))
        return owned(context, appId)
    }
    private fun owned(context: Context, appId: Int = 0): Cursor = EntryPointAccessors.fromApplication(context.applicationContext,
        FrontendSyncManager.FrontendSyncEntryPoint::class.java).steamAppDao().frontendGames(PrefManager.steamUserAccountId, appId)

    /** The account's games that are installed here. Whoever asks for them checks who may know. */
    fun installed(context: Context): List<Pair<Int, String>> = owned(context).use { c ->
        buildList { while (c.moveToNext()) if (c.getInt(2) == 1) add(c.getInt(0) to c.getString(1)) }
    }
}

class SteamLibraryAccessActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (callingPackage !in RetroStore.frontends) { finish(); return }
        val asking = packageManager.run { getApplicationLabel(getApplicationInfo(requireNotNull(callingPackage), 0)) }
        val dialog = AlertDialog.Builder(this).setTitle(getString(R.string.steam_library_sharing, asking))
            .setOnCancelListener { finish() }
        if (!SteamUtils.hasStoredCredentials() || PrefManager.steamUserAccountId == 0) {
            dialog.setMessage(R.string.steam_library_sign_in).setPositiveButton(android.R.string.ok) { _, _ -> finish() }
        } else {
            dialog.setMessage(getString(R.string.steam_library_consent, asking))
                .setPositiveButton(R.string.steam_library_share) { _, _ ->
                    RetroStore.account(this).edit().putInt("account", PrefManager.steamUserAccountId).commit()
                    setResult(RESULT_OK, Intent().setData(RetroStore.library).addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION))
                    finish()
                }.setNegativeButton(android.R.string.cancel) { _, _ -> finish() }
            if (RetroStore.connected(this)) dialog.setNeutralButton(R.string.steam_library_disconnect) { _, _ ->
                RetroStore.account(this).edit().remove("account").commit()
                revokeUriPermission(RetroStore.library, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                RetroStore.changed(this)
                finish()
            }
        }
        dialog.show()
    }
}

class SteamLibraryProvider : ContentProvider() {
    // A query from the store can start the process: providers are published before PluviaApp.onCreate
    // has run, so the first query would read preferences that nothing has initialised yet.
    override fun onCreate(): Boolean {
        PrefManager.init(requireNotNull(context))
        return true
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?,
                       sortOrder: String?): Cursor {
        require(uri == RetroStore.library)
        return RetroStore.games(requireNotNull(context))
    }
    override fun getType(uri: Uri) = "vnd.android.cursor.dir/vnd.app.gamenative.steam-game"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
}
