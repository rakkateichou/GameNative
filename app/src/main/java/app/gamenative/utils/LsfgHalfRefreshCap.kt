package app.gamenative.utils

/**
 * Half-refresh cap for LSFG frame generation.
 *
 * The native pacer never shows more frames than the panel does: once the game's frames times the multiplier pass
 * the refresh rate, it paces to the refresh rate. A game between half the refresh rate and the refresh rate
 * (35-52 fps on a 60 Hz panel) then gets a generated frame after some of its frames and none after others: the panel
 * shows 60, but an uneven mix of real and generated frames, with the GPU at full load. Capped at half the refresh
 * rate, the same game gets exactly one generated frame per game frame: an even 2x that fills the panel, at a lower
 * GPU load. With 3x and 4x the cap is half the refresh rate too: at that rate the panel has room for one generated
 * frame per game frame, and the pacer generates exactly that.
 *
 * The mode is per container ([LsfgVkManager.EXTRA_HALF_REFRESH_CAP]):
 * - [LsfgHalfRefreshMode.OFF], the default: no cap.
 * - [LsfgHalfRefreshMode.ALWAYS]: capped whenever frame generation runs, from the game's first frame.
 * - [LsfgHalfRefreshMode.AUTO]: capped while the game can't hold the refresh rate ([LsfgHalfRefreshAuto]).
 *
 * In every mode a limiter the user set below the refresh rate wins: the cap only stands in for a limiter that is
 * off, or at or above the refresh rate (where it doesn't limit anything LSFG shows). "Set" means saved: until the
 * user changes it, the session runs its limiter "on at 60" without saving it, and the layer doesn't apply that.
 */
enum class LsfgHalfRefreshMode(val extraValue: String) {
    OFF("off"),
    AUTO("auto"),
    ALWAYS("always"),
    ;

    companion object {
        @JvmStatic
        fun fromExtra(value: String?): LsfgHalfRefreshMode =
            entries.firstOrNull { it.extraValue.equals(value?.trim(), ignoreCase = true) } ?: OFF
    }
}

object LsfgHalfRefreshCap {
    /** Half the refresh rate: two panel refreshes per game frame. 0 when the rate is unknown. */
    fun capFps(refreshHz: Int): Int = if (refreshHz >= 2) refreshHz / 2 else 0

    /**
     * Whether the cap may act at all: frame generation runs, the refresh rate is known, and the limiter the user set
     * ([userLimitFps], 0 = none or off) doesn't already hold the game below the refresh rate.
     */
    fun applies(userLimitFps: Int, refreshHz: Int, generating: Boolean): Boolean =
        generating && refreshHz >= 2 && (userLimitFps <= 0 || userLimitFps >= refreshHz)

    /**
     * The cap a session starts with, for the config written at launch: [LsfgHalfRefreshMode.ALWAYS] caps from the
     * first frame; [LsfgHalfRefreshMode.AUTO] starts uncapped and decides once the game runs. 0 = no cap.
     */
    fun launchCapFps(mode: LsfgHalfRefreshMode, userLimitFps: Int, refreshHz: Int, generating: Boolean): Int =
        if (mode == LsfgHalfRefreshMode.ALWAYS && applies(userLimitFps, refreshHz, generating)) capFps(refreshHz) else 0
}

/**
 * The automatic mode's decision, fed one sample of the game's own frame rate about once a second.
 *
 * - Uncapped: a game that spends [SHORT_SAMPLES_BEFORE_CAP] samples in the uneven band (above half the refresh rate
 *   by more than [UNEVEN_MARGIN_HZ], below the refresh rate by more than [HOLD_MARGIN_HZ]) gets capped. A sample at
 *   the refresh rate starts the count over. Samples below the band (loading screens, stalls, a game that can't even
 *   reach half the refresh rate, where the multiplier already fits the panel) neither count nor reset.
 * - Capped: the game now runs at half the refresh rate, so its frame rate no longer says whether it could hold the
 *   full rate. After a backoff ([PROBE_BACKOFF_SAMPLES], counted only while frames flow) the cap comes off for a
 *   probe.
 * - Probe: [PROBE_RAMP_SAMPLES] samples to ramp up, then [PROBE_WATCH_SAMPLES] samples watched. A mean at the
 *   refresh rate ends the cap; anything less puts it back and lengthens the next backoff. A probe is the one time
 *   the automatic mode shows today's uneven pacing again, for about 8 seconds.
 * - A cap the game keeps running above for [OVERSHOOT_SAMPLES_BEFORE_GIVING_UP] samples isn't reaching it (no
 *   limiter covers its present path): the mode gives up for the session rather than tell the tuners a target the
 *   game never runs at.
 *
 * Pure logic: the owner measures, applies the cap and resets this when the mode or the conditions change.
 */
class LsfgHalfRefreshAuto {
    companion object {
        /** The game holds the refresh rate at this close to it. */
        const val HOLD_MARGIN_HZ = 3f

        /** Above half the refresh rate by more than this, the multiplier overfills the panel. */
        const val UNEVEN_MARGIN_HZ = 1f

        /** Above the cap by more than this, the game isn't capped. */
        const val OVERSHOOT_MARGIN_HZ = 5f

        const val SHORT_SAMPLES_BEFORE_CAP = 10
        const val PROBE_RAMP_SAMPLES = 3
        const val PROBE_WATCH_SAMPLES = 5
        const val OVERSHOOT_SAMPLES_BEFORE_GIVING_UP = 10

        /** Capped samples before the first probe, the second, the third and every later one. */
        val PROBE_BACKOFF_SAMPLES = intArrayOf(120, 300, 600, 1200)

        const val STATE_UNCAPPED = "uncapped"
        const val STATE_CAPPED = "capped"
        const val STATE_PROBE = "probe"
        const val STATE_GAVE_UP = "gave-up"
    }

    var state: String = STATE_UNCAPPED
        private set

    /** Whether the game should be capped now. */
    val capped: Boolean
        get() = state == STATE_CAPPED

    private var shortSamples = 0
    private var backoffSamples = 0
    private var failedProbes = 0
    private var probeSamples = 0
    private var probeFpsSum = 0f
    private var overshootSamples = 0

    fun onSample(gameFps: Float, refreshHz: Int) {
        if (refreshHz < 2 || gameFps.isNaN() || gameFps < 0f) return
        val holds = gameFps >= refreshHz - HOLD_MARGIN_HZ
        when (state) {
            STATE_UNCAPPED -> {
                when {
                    holds -> shortSamples = 0
                    gameFps > refreshHz / 2f + UNEVEN_MARGIN_HZ -> shortSamples++
                }
                if (shortSamples >= SHORT_SAMPLES_BEFORE_CAP) cap()
            }

            STATE_CAPPED -> {
                val cap = LsfgHalfRefreshCap.capFps(refreshHz)
                overshootSamples = if (gameFps > cap + OVERSHOOT_MARGIN_HZ) overshootSamples + 1 else 0
                if (overshootSamples >= OVERSHOOT_SAMPLES_BEFORE_GIVING_UP) {
                    state = STATE_GAVE_UP
                    return
                }
                if (gameFps > 0f) backoffSamples--
                if (backoffSamples <= 0) {
                    state = STATE_PROBE
                    probeSamples = 0
                    probeFpsSum = 0f
                }
            }

            STATE_PROBE -> {
                probeSamples++
                if (probeSamples <= PROBE_RAMP_SAMPLES) return
                probeFpsSum += gameFps
                val watched = probeSamples - PROBE_RAMP_SAMPLES
                if (watched < PROBE_WATCH_SAMPLES) return
                if (probeFpsSum / watched >= refreshHz - HOLD_MARGIN_HZ) {
                    failedProbes = 0
                    shortSamples = 0
                    state = STATE_UNCAPPED
                } else {
                    failedProbes++
                    cap()
                }
            }

            STATE_GAVE_UP -> Unit
        }
    }

    /** Back to uncapped, with every counter cleared. */
    fun reset() {
        state = STATE_UNCAPPED
        shortSamples = 0
        backoffSamples = 0
        failedProbes = 0
        probeSamples = 0
        probeFpsSum = 0f
        overshootSamples = 0
    }

    private fun cap() {
        state = STATE_CAPPED
        shortSamples = 0
        overshootSamples = 0
        backoffSamples = PROBE_BACKOFF_SAMPLES[failedProbes.coerceAtMost(PROBE_BACKOFF_SAMPLES.size - 1)]
    }
}

/**
 * One session's half-refresh cap: the container's mode, the automatic mode's state, and the game's frame rate
 * measured from a frame counter. Pure logic, owned by the session screen.
 */
class LsfgHalfRefreshSession(mode: LsfgHalfRefreshMode) {
    private val auto = LsfgHalfRefreshAuto()
    private var lastFrames = -1L
    private var lastMs = 0L

    var mode: LsfgHalfRefreshMode = mode
        set(value) {
            if (field == value) return
            field = value
            auto.reset()
        }

    /** The automatic mode's state, for logs. */
    val autoState: String
        get() = auto.state

    /** True while the automatic mode has the cap off to probe whether the game holds the refresh rate again. */
    val probing: Boolean
        get() = mode == LsfgHalfRefreshMode.AUTO && auto.state == LsfgHalfRefreshAuto.STATE_PROBE

    /** The cap to apply now in fps, 0 for none. */
    fun capFps(userLimitFps: Int, refreshHz: Int, generating: Boolean): Int {
        if (!LsfgHalfRefreshCap.applies(userLimitFps, refreshHz, generating)) return 0
        val engaged = when (mode) {
            LsfgHalfRefreshMode.OFF -> false
            LsfgHalfRefreshMode.ALWAYS -> true
            LsfgHalfRefreshMode.AUTO -> auto.capped
        }
        return if (engaged) LsfgHalfRefreshCap.capFps(refreshHz) else 0
    }

    /**
     * Feeds one sample, about once a second. [counterFrames] is a monotonic frame counter that ticks [frameStride]
     * times per game frame (the multiplier where generated frames pass through it, see
     * [app.gamenative.powercontrol.metrics.lsfgFrameSampleStride]); [nowMs] is a monotonic clock.
     */
    fun onTick(nowMs: Long, counterFrames: Long, frameStride: Int, userLimitFps: Int, refreshHz: Int, generating: Boolean) {
        val fps = gameFps(nowMs, counterFrames, frameStride)
        if (mode != LsfgHalfRefreshMode.AUTO || !LsfgHalfRefreshCap.applies(userLimitFps, refreshHz, generating)) {
            auto.reset()
            return
        }
        if (fps != null) auto.onSample(fps, refreshHz)
    }

    private fun gameFps(nowMs: Long, frames: Long, stride: Int): Float? {
        val previousFrames = lastFrames
        val previousMs = lastMs
        lastFrames = frames
        lastMs = nowMs
        if (previousFrames < 0 || frames < previousFrames || nowMs <= previousMs) return null
        // A long gap (the session was suspended) is no sample of how the game runs.
        if (nowMs - previousMs > MAX_SAMPLE_GAP_MS) return null
        return (frames - previousFrames) * 1000f / (nowMs - previousMs) / stride.coerceAtLeast(1)
    }

    private companion object {
        const val MAX_SAMPLE_GAP_MS = 5_000L
    }
}
