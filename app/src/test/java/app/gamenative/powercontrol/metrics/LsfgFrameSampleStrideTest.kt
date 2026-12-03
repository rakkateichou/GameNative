package app.gamenative.powercontrol.metrics

import org.junit.Assert.assertEquals
import org.junit.Test

class LsfgFrameSampleStrideTest {

    /** Ring timestamps for [seconds] of frames at [rate] per second. */
    private fun ring(rate: Int, seconds: Int): LongArray =
        LongArray(rate * seconds + 1) { 1_000_000_000L + it * 1_000_000_000L / rate }

    private fun fps(ring: LongArray, stride: Int): Float =
        computeFrameWindowStats(ring, ring.size, 0L, LongArray(ring.size), stride).fps

    @Test
    fun `native backend at x2 reports the game's own rate`() {
        // The host renderer generates after the X server, so the ring holds the game's 60 frames only.
        val stride = lsfgFrameSampleStride(generating = true, multiplier = 2, generatedFramesInRing = false)
        assertEquals(60f, fps(ring(60, 2), stride), 0.5f)
    }

    @Test
    fun `native backend at x3 reports a 30 fps game as 30`() {
        val stride = lsfgFrameSampleStride(generating = true, multiplier = 3, generatedFramesInRing = false)
        assertEquals(30f, fps(ring(30, 2), stride), 0.5f)
    }

    @Test
    fun `layer and presenter backends still divide out their generated frames`() {
        // The guest layer presents real and generated frames to the X server: 30 fps x2 = 60 ring entries a second.
        val stride = lsfgFrameSampleStride(generating = true, multiplier = 2, generatedFramesInRing = true)
        assertEquals(2, stride)
        assertEquals(30f, fps(ring(60, 2), stride), 0.5f)
        assertEquals(4, lsfgFrameSampleStride(generating = true, multiplier = 4, generatedFramesInRing = true))
    }

    @Test
    fun `no generation means one entry per frame`() {
        assertEquals(1, lsfgFrameSampleStride(generating = false, multiplier = 2, generatedFramesInRing = true))
        assertEquals(1, lsfgFrameSampleStride(generating = true, multiplier = 0, generatedFramesInRing = true))
        assertEquals(1, lsfgFrameSampleStride(generating = true, multiplier = 1, generatedFramesInRing = true))
    }
}
