package app.gamenative.ui.components

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SlatsTest {
    @Test
    fun `strips light up one after another`() {
        assertEquals(List(8) { 0f }, List(8) { Slats.lit(it, 0f) })
        assertEquals(List(8) { 1f }, List(8) { Slats.lit(it, 1f) })
        val halfway = List(8) { Slats.lit(it, 0.5f) }
        assertEquals(listOf(1f, 1f, 1f, 1f, 0f, 0f, 0f, 0f), halfway)
        val inTheFifth = Slats.lit(4, 0.55f)
        assertTrue(inTheFifth > 0f && inTheFifth < 1f)
    }

    @Test
    fun `progress outside its range changes nothing`() {
        assertEquals(0f, Slats.lit(0, -1f), 0f)
        assertEquals(1f, Slats.lit(7, 2f), 0f)
    }

    @Test
    fun `the strips cover the whole picture with even gaps`() {
        val strips = List(Slats.COUNT) { Slats.strip(it, 832f, 372f, gap = 4f) }
        assertTrue(strips.first().topLeft <= 2f && strips.first().bottomLeft < 0f)
        assertTrue(strips.last().topRight > 832f && strips.last().bottomRight >= 830f)
        strips.zipWithNext { a, b ->
            assertEquals(4f, b.topLeft - a.topRight, 0.01f)
            assertEquals(4f, b.bottomLeft - a.bottomRight, 0.01f)
        }
        assertEquals(54f, strips[3].topLeft - strips[3].bottomLeft, 0.01f)
    }

    @Test
    fun `logos of any shape stay inside the footer and keep their shape`() {
        for ((w, h) in listOf(1000 to 100, 600 to 300, 300 to 300, 100 to 700)) {
            val (width, height) = Slats.logoSize(w, h)
            assertTrue(width <= 240.01f && height <= 66.01f)
            assertEquals(w.toFloat() / h, width / height, 0.01f)
        }
    }

    @Test
    fun `a step's detail gets a line of its own`() {
        assertEquals("Setting up Wine files" to "unpacking proton-9.0, 0:12", Slats.statusLines("Setting up Wine files (unpacking proton-9.0, 0:12)"))
        assertEquals("Launching game" to null, Slats.statusLines("Launching game"))
        assertEquals("" to null, Slats.statusLines(""))
        assertEquals("(odd)" to null, Slats.statusLines("(odd)"))
        assertEquals("Step (one) of two" to null, Slats.statusLines("Step (one) of two"))
    }

    private fun logo(vararg rows: String, ink: Int): IntArray =
        rows.flatMap { row -> row.map { if (it == '#') ink else 0 } }.toIntArray()

    private val wordmark = arrayOf(
        "..........",
        ".##.#.##..",
        ".#..#.#.#.",
        ".##.#.##..",
        "..........",
    )

    @Test
    fun `a black logo gets the light ground, a white or coloured one stays on black`() {
        assertTrue(ArtTone.needsLightGround(logo(*wordmark, ink = 0xFF000000.toInt()), 10, 5))
        assertTrue(ArtTone.needsLightGround(logo(*wordmark, ink = 0xFF1A0A0A.toInt()), 10, 5))
        assertFalse(ArtTone.needsLightGround(logo(*wordmark, ink = 0xFFFFFFFF.toInt()), 10, 5))
        assertFalse(ArtTone.needsLightGround(logo(*wordmark, ink = 0xFFE07020.toInt()), 10, 5))
        assertFalse(ArtTone.needsLightGround(IntArray(50), 10, 5))
    }

    @Test
    fun `the empty margin of a logo is cut, a faint glow is kept`() {
        assertArrayEquals(intArrayOf(1, 1, 9, 4), ArtTone.visibleBounds(logo(*wordmark, ink = -1), 10, 5))
        val glow = logo(*wordmark, ink = -1).also { it[9] = 0x20FFFFFF; it[40] = 0x02FFFFFF }
        assertArrayEquals(intArrayOf(1, 0, 10, 4), ArtTone.visibleBounds(glow, 10, 5))
        assertNull(ArtTone.visibleBounds(IntArray(50), 10, 5))
    }

    @Test
    fun `only near-black art is brightened`() {
        fun grey(value: Int) = 0xFF000000.toInt() or (value * 0x010101)
        assertEquals(1f, ArtTone.brightening(IntArray(100) { grey(200) }), 0f)
        assertEquals(3.2f, ArtTone.brightening(IntArray(100) { grey(20) }), 0.01f)
        // dark art with some bright parts is meant to look like that
        assertEquals(1f, ArtTone.brightening(IntArray(100) { grey(if (it < 15) 220 else 10) }), 0f)
        assertEquals(1f, ArtTone.brightening(IntArray(0)), 0f)
    }
}
