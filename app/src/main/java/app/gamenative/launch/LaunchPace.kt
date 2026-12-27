package app.gamenative.launch

import kotlin.math.min
import kotlin.math.pow

/**
 * How far along a launch looks. The boot steps alone make a poor measure: with everything set up already they are
 * done within moments, and the game then takes most of the wait to open its window. So the splash paces itself by
 * how long the game took to start the last few times, and the steps only hold it back while they have real work
 * left (a first boot, a download).
 */
data class LaunchPace(
    /** On [android.os.SystemClock.elapsedRealtime]'s clock. */
    val startedAtMs: Long,
    val expectedMs: Long,
) {
    /** [reported] is the boot steps' own progress, negative while they report none. */
    fun progress(nowMs: Long, reported: Float): Float {
        val elapsed = (nowMs - startedAtMs).coerceAtLeast(0L)
        val paced = if (elapsed <= expectedMs) {
            AT_EXPECTED * elapsed / expectedMs
        } else {
            // late: each further expected time covers half of what is left, so it slows down but never stands still
            val late = (elapsed - expectedMs).toFloat() / expectedMs
            AT_EXPECTED + (MOST - AT_EXPECTED) * (1f - 0.5f.pow(late))
        }
        return if (reported < 0f) paced else min(paced, reported)
    }

    companion object {
        const val UNKNOWN_MS = 20_000L
        private const val AT_EXPECTED = 0.9f
        private const val MOST = 0.98f
        private const val KEPT = 3
        private val SENSIBLE_MS = 3_000L..120_000L

        /** What to expect after [earlier] launches, latest last: the middle one, the shorter of two. */
        fun expectedMs(earlier: List<Long>): Long =
            (earlier.sorted().getOrNull((earlier.size - 1) / 2) ?: UNKNOWN_MS).coerceIn(SENSIBLE_MS)

        fun remember(earlier: List<Long>, tookMs: Long): List<Long> = (earlier + tookMs).takeLast(KEPT)
    }
}
