package app.gamenative.ui.components

import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Measures of the booting splash. The game's art is cut into slanted strips that light up from left to right while
 * the game starts; under them stand the game's logo and what the boot is doing. Lengths are in dp.
 */
internal object Slats {
    const val COUNT = 8

    /** How far a strip's top edge is shifted to the right of its bottom edge, per dp of its height. */
    const val SLANT = 54f / 372f
    const val GAP = 4f

    /** The coloured art rises by this much into a strip as it lights up. */
    const val RISE = 20f
    const val FOOTER_HEIGHT = 96f

    /** Brightness of a strip that is still waiting. */
    const val UNLIT = 0.22f

    /** How lit strip [index] is (0..1) at [progress] of the whole launch: the strips fill one after another. */
    fun lit(index: Int, progress: Float): Float {
        val own = (progress.coerceIn(0f, 1f) * COUNT - index).coerceIn(0f, 1f)
        return 1f - (1f - own).pow(3)
    }

    /** Corner x positions of a strip; the top corners are at y = 0, the bottom ones at the picture's height. */
    data class Strip(val topLeft: Float, val topRight: Float, val bottomRight: Float, val bottomLeft: Float)

    /** Strip [index] of a picture of [width] x [height]. The outer strips run past the edges, so no corner stays empty. */
    fun strip(index: Int, width: Float, height: Float, gap: Float): Strip {
        val slant = SLANT * height
        val pitch = (width + slant) / COUNT
        val bottom = index * pitch - slant
        val top = bottom + slant
        return Strip(
            topLeft = top + gap / 2,
            topRight = top + pitch - gap / 2,
            bottomRight = bottom + pitch - gap / 2,
            bottomLeft = bottom + gap / 2,
        )
    }

    private const val LOGO_AREA = 9500f
    private const val LOGO_MAX_WIDTH = 240f
    private const val LOGO_MAX_HEIGHT = 66f

    /** Size of a logo of the given shape. Every logo gets about the same area, so wide and square ones weigh the same. */
    fun logoSize(width: Int, height: Int): Pair<Float, Float> {
        val aspect = width.toFloat() / height
        val w = sqrt(LOGO_AREA * aspect)
        val h = w / aspect
        val fit = min(1f, min(LOGO_MAX_WIDTH / w, LOGO_MAX_HEIGHT / h))
        return w * fit to h * fit
    }

    /**
     * The step and its detail as separate lines: "Setting up Wine files (unpacking x, 0:12)" gives the step and
     * "unpacking x, 0:12".
     */
    fun statusLines(status: String): Pair<String, String?> {
        val text = status.trim()
        val open = text.indexOf(" (")
        if (open <= 0 || !text.endsWith(")")) return text to null
        return text.substring(0, open) to text.substring(open + 2, text.length - 1).ifBlank { null }
    }
}

/** What the splash reads off the artwork's pixels (ARGB, not premultiplied) to keep every game's art legible. */
internal object ArtTone {
    const val LIGHT_GROUND = 0xFFECE8DF.toInt()
    private const val BLACK = 0xFF000000.toInt()

    /** Below this a pixel counts as empty. Low, because a soft glow is part of a logo. */
    private const val VISIBLE_ALPHA = 5

    // Measured on 71 logos: black ones have 3 to 99 times more visible edges on the light ground than on black,
    // every logo that reads fine on black stays below 2.
    private const val LIGHT_GROUND_RATIO = 2.5f

    private const val BRIGHT_PARTS_TARGET = 0.42f
    private const val MAX_BRIGHTENING = 3.2f

    /** Left, top, right and bottom (exclusive) of the part of a logo that is not empty; null if all of it is. */
    fun visibleBounds(pixels: IntArray, width: Int, height: Int): IntArray? {
        var left = width
        var top = height
        var right = 0
        var bottom = 0
        for (y in 0 until height) {
            for (x in 0 until width) {
                if ((pixels[y * width + x] ushr 24) <= VISIBLE_ALPHA) continue
                if (x < left) left = x
                if (x >= right) right = x + 1
                if (y < top) top = y
                if (y >= bottom) bottom = y + 1
            }
        }
        return if (right > left) intArrayOf(left, top, right, bottom) else null
    }

    /** Whether a logo gets lost on black (a black wordmark) and needs the light ground. */
    fun needsLightGround(pixels: IntArray, width: Int, height: Int): Boolean {
        val onBlack = edges(pixels, width, height, BLACK)
        val onLight = edges(pixels, width, height, LIGHT_GROUND)
        return onLight > 0f && onLight >= onBlack * LIGHT_GROUND_RATIO
    }

    /** All lightness steps between neighbouring pixels of the logo on [ground]: how much of it can be seen there. */
    private fun edges(pixels: IntArray, width: Int, height: Int, ground: Int): Float {
        val groundLightness = lightness(ground)
        var above = FloatArray(width) { groundLightness }
        var row = FloatArray(width)
        var sum = 0.0
        for (y in 0 until height) {
            var before = groundLightness
            for (x in 0 until width) {
                val here = lightness(over(pixels[y * width + x], ground))
                sum += abs(here - before) + abs(here - above[x])
                before = here
                row[x] = here
            }
            sum += abs(before - groundLightness)
            above = row.also { row = above }
        }
        for (last in above) sum += abs(last - groundLightness)
        return sum.toFloat()
    }

    /**
     * How much to brighten the art, 1 for nearly all of it. On near-black art (Half-Life) a lit strip could not be
     * told from a waiting one.
     */
    fun brightening(pixels: IntArray): Float {
        if (pixels.isEmpty()) return 1f
        val histogram = IntArray(101)
        for (pixel in pixels) histogram[(lightness(pixel) * 100).toInt().coerceIn(0, 100)]++
        var left = pixels.size / 10
        var level = 100
        while (level > 0 && left >= histogram[level]) left -= histogram[level--]
        return (BRIGHT_PARTS_TARGET / (level / 100f).coerceAtLeast(0.01f)).coerceIn(1f, MAX_BRIGHTENING)
    }

    private fun over(pixel: Int, ground: Int): Int {
        val alpha = pixel ushr 24
        fun mix(shift: Int): Int =
            (((pixel ushr shift) and 0xFF) * alpha + ((ground ushr shift) and 0xFF) * (255 - alpha)) / 255
        return BLACK or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    private val linear = FloatArray(256) {
        val c = it / 255f
        if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
    }

    /** Perceived lightness (CIE L*, as 0..1). */
    private fun lightness(pixel: Int): Float {
        val y = 0.2126f * linear[(pixel ushr 16) and 0xFF] +
            0.7152f * linear[(pixel ushr 8) and 0xFF] +
            0.0722f * linear[pixel and 0xFF]
        return if (y > 0.008856f) 1.16f * cbrt(y) - 0.16f else 9.033f * y
    }
}
