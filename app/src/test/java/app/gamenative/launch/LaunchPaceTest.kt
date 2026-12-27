package app.gamenative.launch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchPaceTest {
    private val pace = LaunchPace(startedAtMs = 1_000L, expectedMs = 10_000L)

    @Test
    fun `a launch fills evenly over the time the game usually takes`() {
        assertEquals(0f, pace.progress(1_000L, -1f), 0.001f)
        assertEquals(0.45f, pace.progress(6_000L, -1f), 0.001f)
        assertEquals(0.9f, pace.progress(11_000L, -1f), 0.001f)
    }

    @Test
    fun `a late launch keeps moving but never looks finished`() {
        val shown = listOf(11_000L, 16_000L, 31_000L, 121_000L).map { pace.progress(it, -1f) }
        assertEquals(shown.sorted().distinct(), shown)
        assertTrue(shown.last() <= 0.98f)
    }

    @Test
    fun `boot steps that are quickly done don't fill it ahead of time`() {
        assertEquals(0.09f, pace.progress(2_000L, 0.95f), 0.001f)
    }

    @Test
    fun `boot steps with real work left hold it back`() {
        assertEquals(0.3f, pace.progress(9_000L, 0.3f), 0.001f)
    }

    @Test
    fun `a clock from before the start shows nothing`() {
        assertEquals(0f, pace.progress(0L, -1f), 0.001f)
    }

    @Test
    fun `one slow launch doesn't change what to expect`() {
        assertEquals(LaunchPace.UNKNOWN_MS, LaunchPace.expectedMs(emptyList()))
        assertEquals(60_000L, LaunchPace.expectedMs(listOf(60_000L)))
        assertEquals(15_000L, LaunchPace.expectedMs(listOf(60_000L, 15_000L)))
        assertEquals(16_000L, LaunchPace.expectedMs(listOf(16_000L, 60_000L, 15_000L)))
    }

    @Test
    fun `odd times are kept sensible`() {
        assertEquals(3_000L, LaunchPace.expectedMs(listOf(0L)))
        assertEquals(120_000L, LaunchPace.expectedMs(listOf(3_600_000L)))
    }

    @Test
    fun `only the last three launches count`() {
        assertEquals(listOf(2L, 3L, 4L), LaunchPace.remember(listOf(1L, 2L, 3L), 4L))
    }
}
