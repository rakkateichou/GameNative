package app.gamenative.launch

import app.gamenative.launch.CocoonArt.Kind
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CocoonArtTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun add(path: String, content: String = "x"): File =
        File(folder.root, path).apply { parentFile!!.mkdirs() }.apply { writeText(content) }

    private val art get() = CocoonArt(folder.root)

    @Test
    fun `a Steam game is found by its name, whatever the file name lost`() {
        val blueShift = add("steam/hero/Half-Life_ Blue Shift.png")
        add("steam/hero/Half-Life.png")
        val wright = add("steam/logo/Phoenix Wright Ace Attorney Trilogy.png")
        assertEquals(blueShift, art.find(Kind.HERO, 130, "Half-Life: Blue Shift", isSteam = true))
        assertEquals(wright, art.find(Kind.LOGO, 787480, "Phoenix Wright: Ace Attorney Trilogy™", isSteam = true))
    }

    @Test
    fun `a pinned game is found by its id, before the Steam list`() {
        add("steam/hero/Portal 2.png")
        val pinned = add("shortcut/hero/pinned_app_gamenative_game_620.jpg")
        add("shortcut/hero/pinned_app_gamenative_game_6200.jpg")
        assertEquals(pinned, art.find(Kind.HERO, 620, "Portal 2", isSteam = true))
        assertEquals(pinned, art.find(Kind.HERO, 620, "", isSteam = false))
    }

    @Test
    fun `another store's game doesn't take a Steam game's art`() {
        add("steam/hero/Celeste.png")
        assertNull(art.find(Kind.HERO, 1, "Celeste", isSteam = false))
    }

    @Test
    fun `nothing is found without a match, a name or Cocoon itself`() {
        add("steam/hero/.png")
        add("steam/hero/Celeste.txt")
        add("steam/hero/Hades.png", content = "")
        assertNull(art.find(Kind.HERO, 1, "Celeste", isSteam = true))
        assertNull(art.find(Kind.HERO, 1, "Hades", isSteam = true))
        assertNull(art.find(Kind.HERO, 1, "", isSteam = true))
        assertNull(art.find(Kind.LOGO, 1, "Celeste", isSteam = true))
    }
}
