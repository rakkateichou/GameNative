package app.gamenative.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import app.gamenative.ui.data.SplashArt
import app.gamenative.ui.theme.BricolageGrotesque
import coil.ImageLoader
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Precision
import coil.size.Scale
import com.skydoves.landscapist.coil.LocalCoilImageLoader
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val LightGround = Color(ArtTone.LIGHT_GROUND)
private val DarkInk = Color(0xFF1C1A18)
private const val APPEAR_MS = 800
private const val LOGO_LOAD_WIDTH = 1024
private const val ART_SAMPLE_WIDTH = 160

/** A picture that is done loading; [value] is null when the game has none. A null [Loaded] is still on its way. */
private class Loaded<T>(val value: T?)

private class Hero(val bitmap: Bitmap, val brightening: Float)

private class Logo(val image: ImageBitmap, val onLightGround: Boolean)

/**
 * The game's art in slanted strips that take on colour as the launch gets on, over a footer with the game's logo and
 * the current step. [art] is null while it is still being looked up.
 */
@Composable
internal fun SlatsSplash(
    art: SplashArt?,
    status: String,
    progress: () -> Float,
    onSkip: (() -> Unit)?,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val narrow = maxWidth < 600.dp
        val footerHeight = if (narrow) (Slats.FOOTER_HEIGHT * 1.6f).dp else Slats.FOOTER_HEIGHT.dp
        val hero = rememberHero(art, maxWidth, maxHeight - footerHeight)
        val logo = rememberLogo(art)

        val light = logo?.value?.onLightGround == true
        val ground by animateColorAsState(if (light) LightGround else Color.Black, tween(APPEAR_MS), label = "splashGround")
        val ink by animateColorAsState(if (light) DarkInk else Color.White, tween(APPEAR_MS), label = "splashInk")

        Column(modifier = Modifier.fillMaxSize().background(ground)) {
            Strips(hero = hero, ground = ground, ink = ink, progress = progress, modifier = Modifier.fillMaxWidth().weight(1f))
            Footer(
                name = art?.name.orEmpty(),
                logo = logo,
                status = status,
                ink = ink,
                ground = ground,
                narrow = narrow,
                onSkip = onSkip,
                modifier = Modifier.fillMaxWidth().height(footerHeight).padding(horizontal = if (narrow) 24.dp else 40.dp),
            )
        }
    }
}

@Composable
private fun Strips(hero: Loaded<Hero>?, ground: Color, ink: Color, progress: () -> Float, modifier: Modifier) {
    val shown by animateFloatAsState(if (hero != null) 1f else 0f, tween(APPEAR_MS, easing = EaseOutCubic), label = "splashArt")
    Spacer(
        modifier = modifier
            .clipToBounds()
            .graphicsLayer { alpha = shown }
            .drawWithCache {
                val painter = hero?.let {
                    StripPainter(
                        hero = it.value,
                        width = size.width,
                        height = size.height,
                        gap = Slats.GAP.dp.toPx(),
                        rise = Slats.RISE.dp.toPx(),
                        waitingColor = lerp(ground, ink, 0.24f).toArgb(),
                        litColor = lerp(ground, ink, 0.66f).toArgb(),
                    )
                }
                onDrawBehind { drawIntoCanvas { canvas -> painter?.draw(canvas.nativeCanvas, progress()) } }
            },
    )
}

/** Draws the strips from [hero]'s art, or in plain colours for a game without any. */
private class StripPainter(
    hero: Hero?,
    width: Float,
    height: Float,
    gap: Float,
    private val rise: Float,
    waitingColor: Int,
    litColor: Int,
) {
    private val shapes = List(Slats.COUNT) { index ->
        val strip = Slats.strip(index, width, height, gap)
        Path().apply {
            moveTo(strip.topLeft, 0f)
            lineTo(strip.topRight, 0f)
            lineTo(strip.bottomRight, height)
            lineTo(strip.bottomLeft, height)
            close()
        }
    }

    // the art covers the picture and the way it rises, so no strip shows an edge of it
    private val place = Matrix().apply {
        if (hero == null) return@apply
        val scale = max(width / hero.bitmap.width, (height + 2 * rise) / hero.bitmap.height)
        setScale(scale, scale)
        postTranslate((width - hero.bitmap.width * scale) / 2, (height - hero.bitmap.height * scale) / 2)
    }

    private val waiting = paint(hero, waitingColor, saturation = 0f, brightness = Slats.UNLIT)

    // one for each strip: a shader has a single position, and every strip's art is at its own height
    private val lit = List(Slats.COUNT) { paint(hero, litColor, saturation = 1f, brightness = 1f) }
    private val moved = Matrix()

    private fun paint(hero: Hero?, plain: Int, saturation: Float, brightness: Float) =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            if (hero == null) {
                color = plain
                return@apply
            }
            shader = BitmapShader(hero.bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(place) }
            val gain = brightness * hero.brightening
            if (saturation != 1f || gain != 1f) {
                val tone = ColorMatrix().apply { setSaturation(saturation) }
                tone.postConcat(ColorMatrix().apply { setScale(gain, gain, gain, 1f) })
                colorFilter = ColorMatrixColorFilter(tone)
            }
        }

    fun draw(canvas: android.graphics.Canvas, progress: Float) {
        shapes.forEachIndexed { index, shape ->
            val amount = Slats.lit(index, progress)
            if (amount < 1f) canvas.drawPath(shape, waiting)
            if (amount > 0f) {
                val paint = lit[index]
                paint.alpha = (amount * 255).roundToInt()
                paint.shader?.let {
                    moved.set(place)
                    moved.postTranslate(0f, (1f - amount) * rise)
                    it.setLocalMatrix(moved)
                }
                canvas.drawPath(shape, paint)
            }
        }
    }
}

@Composable
private fun Footer(
    name: String,
    logo: Loaded<Logo>?,
    status: String,
    ink: Color,
    ground: Color,
    narrow: Boolean,
    onSkip: (() -> Unit)?,
    modifier: Modifier,
) {
    if (narrow) {
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
            Title(name, logo, ink)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Status(status, ink, TextAlign.Start, Modifier.weight(1f))
                SplashSkipButton(onSkip = onSkip, ink = ink, ground = ground, modifier = Modifier.padding(start = 16.dp))
            }
        }
    } else {
        Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.widthIn(max = 420.dp)) { Title(name, logo, ink) }
            Status(status, ink, TextAlign.End, Modifier.weight(1f).padding(start = 32.dp))
            SplashSkipButton(onSkip = onSkip, ink = ink, ground = ground, modifier = Modifier.padding(start = 20.dp))
        }
    }
}

/** The game's logo, or its name in large type when it has none. */
@Composable
private fun Title(name: String, logo: Loaded<Logo>?, ink: Color) {
    val shown by animateFloatAsState(if (logo != null) 1f else 0f, tween(APPEAR_MS, easing = EaseOutCubic), label = "splashTitle")
    val image = logo?.value?.image
    if (image != null) {
        val (width, height) = Slats.logoSize(image.width, image.height)
        Image(
            bitmap = image,
            contentDescription = name,
            filterQuality = FilterQuality.High,
            modifier = Modifier.size(width.dp, height.dp).graphicsLayer { alpha = shown },
        )
    } else {
        Text(
            text = name,
            style = TextStyle(fontFamily = BricolageGrotesque, fontWeight = FontWeight.ExtraBold, fontSize = 28.sp, lineHeight = 30.sp),
            color = ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.graphicsLayer { alpha = shown },
        )
    }
}

@Composable
private fun Status(status: String, ink: Color, align: TextAlign, modifier: Modifier) {
    val (step, detail) = Slats.statusLines(status)
    // digits of equal width: the elapsed time would otherwise shift the line every second
    val style = TextStyle(
        fontFamily = BricolageGrotesque,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontFeatureSettings = "tnum",
        textAlign = align,
    )
    Column(modifier = modifier) {
        Text(text = step, style = style, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
        if (detail != null) {
            Text(
                text = detail,
                style = style.copy(fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp),
                color = ink.copy(alpha = 0.65f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun rememberHero(art: SplashArt?, width: Dp, height: Dp): Loaded<Hero>? {
    val context = LocalContext.current
    val loader = LocalCoilImageLoader.current ?: context.imageLoader
    val density = LocalDensity.current
    val widthPx = with(density) { width.roundToPx() }
    val heightPx = with(density) { (height + (2 * Slats.RISE).dp).roundToPx() }
    val hero by produceState<Loaded<Hero>?>(null, art, widthPx, heightPx) {
        if (art == null) {
            value = null
            return@produceState
        }
        val bitmap = loader.firstOf(context, art.heroes) { size(widthPx, heightPx).scale(Scale.FILL) }
        value = Loaded(
            bitmap?.let {
                withContext(Dispatchers.Default) {
                    val sample = Bitmap.createScaledBitmap(it, ART_SAMPLE_WIDTH, max(1, ART_SAMPLE_WIDTH * it.height / it.width), true)
                    Hero(it, ArtTone.brightening(sample.pixels()))
                }
            },
        )
    }
    return hero
}

@Composable
private fun rememberLogo(art: SplashArt?): Loaded<Logo>? {
    val context = LocalContext.current
    val loader = LocalCoilImageLoader.current ?: context.imageLoader
    val logo by produceState<Loaded<Logo>?>(null, art) {
        if (art == null) {
            value = null
            return@produceState
        }
        val bitmap = loader.firstOf(context, art.logos) { size(LOGO_LOAD_WIDTH, LOGO_LOAD_WIDTH).scale(Scale.FIT) }
        value = Loaded(bitmap?.let { withContext(Dispatchers.Default) { trimmedLogo(it, art.lightGround) } })
    }
    return logo
}

/** The logo without the empty margin around it; null when nothing of it can be seen. */
private fun trimmedLogo(bitmap: Bitmap, lightGround: Boolean): Logo? {
    val (left, top, right, bottom) = ArtTone.visibleBounds(bitmap.pixels(), bitmap.width, bitmap.height) ?: return null
    val trimmed = Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
    return Logo(trimmed.asImageBitmap(), lightGround || ArtTone.needsLightGround(trimmed.pixels(), trimmed.width, trimmed.height))
}

private fun Bitmap.pixels(): IntArray = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }

/** The first of [urls] that loads, as a bitmap whose pixels can be read. */
private suspend fun ImageLoader.firstOf(
    context: Context,
    urls: List<String>,
    configure: ImageRequest.Builder.() -> ImageRequest.Builder,
): Bitmap? {
    for (url in urls) {
        val request = ImageRequest.Builder(context).data(url).allowHardware(false).precision(Precision.INEXACT).configure().build()
        val drawable = (execute(request) as? SuccessResult)?.drawable ?: continue
        if (drawable.intrinsicWidth <= 0 || drawable.intrinsicHeight <= 0) continue
        return drawable.toBitmap(config = Bitmap.Config.ARGB_8888)
    }
    return null
}
