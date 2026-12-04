package app.gamenative.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LsfgHalfRefreshCapTest {

    /** A session screen in miniature: a frame counter, a 1 s tick, and the cap the session would apply. */
    private class Session(
        mode: LsfgHalfRefreshMode,
        var refreshHz: Int = 60,
        var userLimitFps: Int = 60,
        var generating: Boolean = true,
        var stride: Int = 1,
    ) {
        val session = LsfgHalfRefreshSession(mode)
        private var nowMs = 1_000_000L
        private var frames = 0L
        private var fraction = 0.0

        val capFps: Int
            get() = session.capFps(userLimitFps, refreshHz, generating)

        /** [seconds] of the game rendering [uncappedFps] when free, or the cap when one is in force. */
        fun play(uncappedFps: Double, seconds: Int) {
            repeat(seconds) {
                val cap = capFps
                val fps = if (cap > 0) minOf(uncappedFps, cap.toDouble()) else uncappedFps
                fraction += fps * stride
                val whole = fraction.toLong()
                frames += whole
                fraction -= whole
                nowMs += 1_000L
                session.onTick(nowMs, frames, stride, userLimitFps, refreshHz, generating)
            }
        }

        fun pause(ms: Long) {
            nowMs += ms
        }
    }

    @Test
    fun `mode comes from the container extra and defaults to off`() {
        assertEquals(LsfgHalfRefreshMode.OFF, LsfgHalfRefreshMode.fromExtra(null))
        assertEquals(LsfgHalfRefreshMode.OFF, LsfgHalfRefreshMode.fromExtra(""))
        assertEquals(LsfgHalfRefreshMode.OFF, LsfgHalfRefreshMode.fromExtra("sometimes"))
        assertEquals(LsfgHalfRefreshMode.AUTO, LsfgHalfRefreshMode.fromExtra("auto"))
        assertEquals(LsfgHalfRefreshMode.ALWAYS, LsfgHalfRefreshMode.fromExtra(" Always "))
    }

    @Test
    fun `the cap is half the refresh rate`() {
        assertEquals(30, LsfgHalfRefreshCap.capFps(60))
        assertEquals(45, LsfgHalfRefreshCap.capFps(90))
        assertEquals(60, LsfgHalfRefreshCap.capFps(120))
        assertEquals(0, LsfgHalfRefreshCap.capFps(0))
    }

    @Test
    fun `a user limiter below the refresh rate wins`() {
        // Off, at the refresh rate, or above it (the slider goes to twice the refresh rate): nothing LSFG shows is
        // limited, so the cap may stand in.
        assertTrue(LsfgHalfRefreshCap.applies(0, 60, generating = true))
        assertTrue(LsfgHalfRefreshCap.applies(60, 60, generating = true))
        assertTrue(LsfgHalfRefreshCap.applies(120, 60, generating = true))
        // A limiter the user set below the refresh rate is theirs, whether above the cap or below it.
        assertEquals(false, LsfgHalfRefreshCap.applies(45, 60, generating = true))
        assertEquals(false, LsfgHalfRefreshCap.applies(25, 60, generating = true))
        // No frame generation, or no known refresh rate: nothing to do.
        assertEquals(false, LsfgHalfRefreshCap.applies(0, 60, generating = false))
        assertEquals(false, LsfgHalfRefreshCap.applies(0, 0, generating = true))
    }

    @Test
    fun `only always caps at launch`() {
        assertEquals(30, LsfgHalfRefreshCap.launchCapFps(LsfgHalfRefreshMode.ALWAYS, 60, 60, generating = true))
        assertEquals(0, LsfgHalfRefreshCap.launchCapFps(LsfgHalfRefreshMode.AUTO, 60, 60, generating = true))
        assertEquals(0, LsfgHalfRefreshCap.launchCapFps(LsfgHalfRefreshMode.OFF, 60, 60, generating = true))
        assertEquals(0, LsfgHalfRefreshCap.launchCapFps(LsfgHalfRefreshMode.ALWAYS, 45, 60, generating = true))
        assertEquals(0, LsfgHalfRefreshCap.launchCapFps(LsfgHalfRefreshMode.ALWAYS, 60, 60, generating = false))
    }

    @Test
    fun `off never caps`() {
        // Divinity OS EE on the Thor: 44 fps with LSFG x2 on a 60 Hz panel.
        val s = Session(LsfgHalfRefreshMode.OFF)
        s.play(44.0, 300)
        assertEquals(0, s.capFps)
    }

    @Test
    fun `always caps whenever frame generation runs`() {
        val s = Session(LsfgHalfRefreshMode.ALWAYS)
        assertEquals(30, s.capFps)
        s.play(60.0, 60)
        assertEquals(30, s.capFps)
        // A 120 Hz panel with no limiter of the user's: half of 120.
        s.refreshHz = 120
        s.userLimitFps = 0
        assertEquals(60, s.capFps)
        // A 60 the user set on that panel is theirs (and the layer applies it already).
        s.userLimitFps = 60
        assertEquals(0, s.capFps)
        s.userLimitFps = 0
        s.generating = false
        assertEquals(0, s.capFps)
        s.generating = true
        s.refreshHz = 60
        s.userLimitFps = 45
        assertEquals(0, s.capFps)
    }

    @Test
    fun `auto caps a game that can't hold the refresh rate after ten seconds`() {
        val s = Session(LsfgHalfRefreshMode.AUTO)
        // The first tick only starts the frame counter's baseline.
        s.play(44.0, 10)
        assertEquals(0, s.capFps)
        s.play(44.0, 1)
        assertEquals(30, s.capFps)
        assertEquals(LsfgHalfRefreshAuto.STATE_CAPPED, s.session.autoState)
    }

    @Test
    fun `auto caps every game the thor measured between half and full refresh`() {
        // Astroneer 35, Divinity 44, Esoteric Ebb 52 fps with LSFG x2 on the Thor's 60 Hz panel.
        for (fps in listOf(35.0, 44.0, 52.0)) {
            val s = Session(LsfgHalfRefreshMode.AUTO)
            s.play(fps, 30)
            assertEquals("$fps fps", 30, s.capFps)
        }
    }

    @Test
    fun `auto leaves a game at the refresh rate alone`() {
        // Skyrim reaches 60: there is nothing for LSFG to add and nothing to cap.
        val s = Session(LsfgHalfRefreshMode.AUTO)
        s.play(60.0, 600)
        assertEquals(0, s.capFps)
        // Close enough to it counts as holding it.
        val close = Session(LsfgHalfRefreshMode.AUTO)
        close.play(58.0, 600)
        assertEquals(0, close.capFps)
    }

    @Test
    fun `auto leaves a game below half the refresh rate alone`() {
        // 25 fps x2 = 50 fits a 60 Hz panel: every game frame already gets its generated frame.
        val s = Session(LsfgHalfRefreshMode.AUTO)
        s.play(25.0, 600)
        assertEquals(0, s.capFps)
    }

    @Test
    fun `a sample at the refresh rate starts the count over`() {
        val s = Session(LsfgHalfRefreshMode.AUTO)
        s.play(44.0, 9)
        s.play(60.0, 1)
        s.play(44.0, 9)
        assertEquals(0, s.capFps)
        s.play(44.0, 1)
        assertEquals(30, s.capFps)
    }

    @Test
    fun `loading screens neither count nor reset`() {
        val s = Session(LsfgHalfRefreshMode.AUTO)
        s.play(44.0, 7)
        s.play(5.0, 20)
        assertEquals(0, s.capFps)
        s.play(44.0, 4)
        assertEquals(30, s.capFps)
    }

    @Test
    fun `auto probes after two minutes and lifts the cap when the game now holds the refresh rate`() {
        val s = Session(LsfgHalfRefreshMode.AUTO)
        s.play(44.0, 11)
        assertEquals(30, s.capFps)
        // Out of the heavy scene: the game could run 60 now, but the cap holds it at 30.
        s.play(60.0, LsfgHalfRefreshAuto.PROBE_BACKOFF_SAMPLES[0] - 1)
        assertEquals(30, s.capFps)
        s.play(60.0, 1)
        assertEquals("the probe takes the cap off", 0, s.capFps)
        assertEquals(LsfgHalfRefreshAuto.STATE_PROBE, s.session.autoState)
        assertTrue(s.session.probing)
        s.play(60.0, LsfgHalfRefreshAuto.PROBE_RAMP_SAMPLES + LsfgHalfRefreshAuto.PROBE_WATCH_SAMPLES)
        assertEquals(LsfgHalfRefreshAuto.STATE_UNCAPPED, s.session.autoState)
        assertEquals(false, s.session.probing)
        s.play(60.0, 600)
        assertEquals(0, s.capFps)
    }

    @Test
    fun `a failed probe puts the cap back and waits longer for the next one`() {
        val s = Session(LsfgHalfRefreshMode.AUTO)
        s.play(44.0, 11)
        s.play(44.0, LsfgHalfRefreshAuto.PROBE_BACKOFF_SAMPLES[0])
        assertEquals(LsfgHalfRefreshAuto.STATE_PROBE, s.session.autoState)
        s.play(44.0, LsfgHalfRefreshAuto.PROBE_RAMP_SAMPLES + LsfgHalfRefreshAuto.PROBE_WATCH_SAMPLES)
        assertEquals(30, s.capFps)
        // The second probe comes after the second backoff, not the first.
        s.play(44.0, LsfgHalfRefreshAuto.PROBE_BACKOFF_SAMPLES[0])
        assertEquals(30, s.capFps)
        s.play(44.0, LsfgHalfRefreshAuto.PROBE_BACKOFF_SAMPLES[1] - LsfgHalfRefreshAuto.PROBE_BACKOFF_SAMPLES[0])
        assertEquals(LsfgHalfRefreshAuto.STATE_PROBE, s.session.autoState)
        assertEquals(0, s.capFps)
    }

    @Test
    fun `a paused game doesn't use up the backoff`() {
        val s = Session(LsfgHalfRefreshMode.AUTO)
        s.play(44.0, 11)
        // Suspended in the quick menu: no frames for ten minutes.
        s.play(0.0, 600)
        assertEquals(30, s.capFps)
        assertEquals(LsfgHalfRefreshAuto.STATE_CAPPED, s.session.autoState)
    }

    @Test
    fun `auto gives up on a cap the game keeps running above`() {
        // No limiter covers this game's present path: capped or not, it runs at 44.
        val auto = LsfgHalfRefreshAuto()
        repeat(12) { auto.onSample(44f, 60) }
        assertEquals(LsfgHalfRefreshAuto.STATE_CAPPED, auto.state)
        repeat(LsfgHalfRefreshAuto.OVERSHOOT_SAMPLES_BEFORE_GIVING_UP) { auto.onSample(44f, 60) }
        assertEquals(LsfgHalfRefreshAuto.STATE_GAVE_UP, auto.state)
        assertEquals(false, auto.capped)
        repeat(600) { auto.onSample(44f, 60) }
        assertEquals(LsfgHalfRefreshAuto.STATE_GAVE_UP, auto.state)
    }

    @Test
    fun `a user limiter below the refresh rate lifts the automatic cap and starts it over`() {
        val s = Session(LsfgHalfRefreshMode.AUTO)
        s.play(44.0, 11)
        assertEquals(30, s.capFps)
        s.userLimitFps = 40
        s.play(40.0, 5)
        assertEquals(0, s.capFps)
        // Back to a limiter at the refresh rate: the count starts from zero.
        s.userLimitFps = 60
        s.play(44.0, 9)
        assertEquals(0, s.capFps)
        s.play(44.0, 1)
        assertEquals(30, s.capFps)
    }

    @Test
    fun `changing the mode starts auto over`() {
        val s = Session(LsfgHalfRefreshMode.AUTO)
        s.play(44.0, 11)
        assertEquals(30, s.capFps)
        s.session.mode = LsfgHalfRefreshMode.ALWAYS
        assertEquals(30, s.capFps)
        s.session.mode = LsfgHalfRefreshMode.AUTO
        assertEquals(0, s.capFps)
    }

    @Test
    fun `generated frames in the frame counter are divided out`() {
        // The legacy layer presents its generated frames to the X server: at x2 a 60 fps game ticks the counter 120
        // times a second, a 44 fps one 88 times.
        val holding = Session(LsfgHalfRefreshMode.AUTO, stride = 2)
        holding.play(60.0, 60)
        assertEquals(0, holding.capFps)
        val short = Session(LsfgHalfRefreshMode.AUTO, stride = 2)
        short.play(44.0, 11)
        assertEquals(30, short.capFps)
    }

    @Test
    fun `a long gap between samples is not a sample`() {
        val s = Session(LsfgHalfRefreshMode.AUTO)
        s.play(44.0, 10)
        // Suspended for a minute: the frames counted across the gap say nothing about the game's rate.
        s.pause(60_000L)
        s.play(44.0, 1)
        assertEquals(0, s.capFps)
        s.play(44.0, 1)
        assertEquals(30, s.capFps)
    }
}
