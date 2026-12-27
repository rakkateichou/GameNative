package app.gamenative.launch

import android.os.Environment
import java.io.File

/**
 * The art the Cocoon launcher shows for a game, so a launch from it goes on with the same picture. Cocoon keeps it
 * in shared storage: games of its Steam list by name, games pinned from here by their shortcut's id. Finds nothing
 * where Cocoon isn't installed or its folder can't be read.
 */
class CocoonArt(private val media: File) {
    enum class Kind(val folder: String) { HERO("hero"), LOGO("logo") }

    fun find(kind: Kind, gameId: Int, name: String, isSteam: Boolean): File? {
        val pinned = files("shortcut", kind).firstOrNull { it.nameWithoutExtension == "pinned_app_gamenative_game_$gameId" }
        if (pinned != null || !isSteam) return pinned
        val wanted = key(name).ifEmpty { return null }
        return files("steam", kind).firstOrNull { key(it.nameWithoutExtension) == wanted }
    }

    private fun files(platform: String, kind: Kind): List<File> =
        File(media, "$platform/${kind.folder}").listFiles { file -> file.extension.lowercase() in EXTENSIONS && file.length() > 0 }
            ?.sorted().orEmpty()

    /** File names lose characters such as ':' and '®', so only letters and digits count. */
    private fun key(name: String): String = name.lowercase().filter(Char::isLetterOrDigit)

    companion object {
        private val EXTENSIONS = setOf("png", "jpg", "jpeg", "webp")

        fun onDevice(): CocoonArt = CocoonArt(File(Environment.getExternalStorageDirectory(), "Cocoon/downloaded_media"))
    }
}
