package app.gamenative.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.*
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import android.net.Uri
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import app.gamenative.ui.component.focusRing
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.ui.text.font.FontFamily
import app.gamenative.PrefManager
import app.gamenative.data.BootQuizQuestion
import app.gamenative.data.localizedPrompt
import app.gamenative.data.localizedWinBody
import app.gamenative.data.localizedLoseBody
import app.gamenative.data.isPlayable
import app.gamenative.utils.BootAdView
import app.gamenative.utils.LaunchSkip
import com.posthog.PostHog
import kotlinx.coroutines.delay
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.gamenative.R
import app.gamenative.data.BootAdItem
import app.gamenative.data.BootAdRepository
import app.gamenative.data.FeaturedCta
import app.gamenative.data.localizedBody
import app.gamenative.data.localizedLabel
import app.gamenative.data.localizedTitle
import app.gamenative.launch.LaunchPace
import app.gamenative.ui.data.SplashArt
import app.gamenative.ui.screen.library.FeaturedCtaButton
import app.gamenative.ui.theme.PluviaTheme
import com.skydoves.landscapist.ImageOptions
import com.skydoves.landscapist.coil.CoilImage
import java.io.File

@Composable
fun BootingSplash(
    visible: Boolean = true,
    text: String = "Initializing...",
    progress: Float = -1f, // -1 for indeterminate, 0-1 for determinate
    // null while the game's art is still being looked up
    art: SplashArt? = SplashArt(),
    // null: the splash goes by [progress] alone
    pace: LaunchPace? = null,
    bootAd: BootAdItem? = null,
    // run by the device's Back; the splash shows no button for it
    onAbort: (() -> Unit)? = null,
    onDismissAd: ((optOut: Boolean) -> Unit)? = null,
    // false when the splash comes up over a screen it must hide at once (a launch from another app)
    fadeInOnShow: Boolean = true,
) {
    val skipAction = LaunchSkip.action.collectAsStateWithLifecycle().value

    val context = LocalContext.current
    var aborted by remember(pace?.startedAtMs) { mutableStateOf(false) }
    val shownProgress = shownProgress(visible = visible, aborted = aborted, pace = pace, reported = progress)

    // Sponsor backdrop rotates hero art + screenshots
    val adImages = remember(bootAd?.campaignId) {
        bootAd?.let { ad -> (listOf(ad.imageUrl) + ad.screenshots).filter { it.isNotEmpty() } } ?: emptyList()
    }
    // Sponsor videos play from the pre-downloaded file; the house recommendation card
    // streams its store trailer (built only on WiFi).
    val adVideoUri = remember(bootAd?.campaignId, bootAd?.videoUrl) {
        bootAd?.takeIf { it.template == BootAdRepository.TEMPLATE_VIDEO_CARD }?.let { ad ->
            if (ad.sponsored) {
                BootAdRepository.cachedVideoFile(context, ad)?.let(Uri::fromFile)
            } else {
                ad.videoUrl.takeIf { it.isNotEmpty() }?.let(Uri::parse)
            }
        }
    }
    var adImageIndex by remember(bootAd?.campaignId) { mutableStateOf(0) }

    LaunchedEffect(visible, adImages) {
        while (visible && adImages.size > 1) {
            delay(6000)
            adImageIndex = (adImageIndex + 1) % adImages.size
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = if (fadeInOnShow) fadeIn(animationSpec = tween(durationMillis = 400)) else EnterTransition.None,
        exit = fadeOut(animationSpec = tween(durationMillis = 700)),
    ) {
        // not while it fades out: the game has started by then
        BackHandler(enabled = visible && onAbort != null) {
            aborted = true
            onAbort?.invoke()
        }

        val scrimColor = MaterialTheme.colorScheme.scrim
        var adImageFailed by remember(bootAd?.campaignId) { mutableStateOf(false) }
        val activeAd = if (adImageFailed) null else bootAd

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            LaunchedEffect(visible, activeAd?.campaignId, adVideoUri) {
                timber.log.Timber.tag("BootAdTrace").i(
                    "splash: visible=%s activeAd=%s video=%s", visible, activeAd?.campaignId, adVideoUri != null,
                )
            }
            if (activeAd != null && (adVideoUri != null || activeAd.imageUrl.isNotEmpty())) {
                if (adVideoUri != null) {
                    BootAdVideo(
                        uri = adVideoUri,
                        fallbackImageUrl = activeAd.imageUrl,
                    )
                } else Crossfade(
                    targetState = adImageIndex,
                    animationSpec = tween(durationMillis = 800, easing = EaseInOutCubic),
                    label = "adImageCrossfade",
                ) { idx ->
                    val url = adImages.getOrElse(idx) { activeAd.imageUrl }
                    CoilImage(
                        modifier = Modifier.fillMaxSize(),
                        imageModel = { url },
                        imageOptions = ImageOptions(
                            contentScale = ContentScale.Crop,
                            contentDescription = null,
                        ),
                        loading = {},
                        failure = {
                            // Only the primary art disables the card; a bad screenshot just skips
                            if (url == activeAd.imageUrl) {
                                adImageFailed = true
                                BootAdView.imageFailed(activeAd.campaignId)
                            } else if (adImages.size > 1) {
                                adImageIndex = (adImageIndex + 1) % adImages.size
                            }
                        },
                        previewPlaceholder = painterResource(R.drawable.ic_logo_color),
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            brush = Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to scrimColor.copy(alpha = 0.25f),
                                    0.45f to scrimColor.copy(alpha = 0.15f),
                                    1.0f to scrimColor.copy(alpha = 0.85f),
                                ),
                            ),
                        ),
                )
            }

            if (activeAd != null) {
                val shimmerPosition by rememberInfiniteTransition(label = "bootSplash").animateFloat(
                    initialValue = -0.3f,
                    targetValue = 1.3f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(1500, easing = LinearEasing),
                        repeatMode = RepeatMode.Restart,
                    ),
                    label = "shimmer",
                )
                BootAdContent(
                    ad = activeAd,
                    onDismiss = onDismissAd,
                    backdrop = when {
                        adVideoUri != null -> "video"
                        activeAd.imageUrl.isNotEmpty() -> "image"
                        else -> "none"
                    },
                    statusText = text,
                    progress = progress,
                    shimmerPosition = shimmerPosition,
                    scrimColor = scrimColor,
                    onSkip = skipAction,
                )
            } else {
                SlatsSplash(
                    art = art,
                    status = text,
                    progress = { shownProgress.floatValue },
                    onSkip = skipAction,
                )
            }
        }
    }
}

/**
 * What the strips show: never less than before, and full once the game is there. The boot steps report in leaps, so
 * it closes in on them rather than jumping.
 */
@Composable
private fun shownProgress(visible: Boolean, aborted: Boolean, pace: LaunchPace?, reported: Float): FloatState {
    val shown = remember(pace?.startedAtMs) { mutableFloatStateOf(0f) }
    val latest by rememberUpdatedState(reported)
    LaunchedEffect(shown, visible, aborted, pace) {
        if (aborted) return@LaunchedEffect
        if (!visible) {
            if (shown.floatValue > 0f) animate(shown.floatValue, 1f, animationSpec = tween(450)) { value, _ -> shown.floatValue = value }
            return@LaunchedEffect
        }
        while (true) {
            val target = pace?.progress(SystemClock.elapsedRealtime(), latest) ?: latest
            if (target > shown.floatValue) shown.floatValue += (target - shown.floatValue) * 0.15f
            delay(33)
        }
    }
    return shown
}

@OptIn(UnstableApi::class)
@Composable
private fun BootAdVideo(
    uri: Uri,
    fallbackImageUrl: String,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var showFallback by remember(uri) { mutableStateOf(true) }
    var soundOn by remember(uri) { mutableStateOf(false) }

    val exoPlayer = remember(uri) {
        ExoPlayer.Builder(context).build().apply {
            val item = MediaItem.Builder()
                .setUri(uri)
                .apply { if (uri.toString().contains(".m3u8")) setMimeType(MimeTypes.APPLICATION_M3U8) }
                .build()
            setMediaItem(item)
            repeatMode = Player.REPEAT_MODE_ALL
            volume = 0f
            playWhenReady = true
            prepare()
        }
    }

    DisposableEffect(exoPlayer, lifecycleOwner) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                showFallback = false
                BootAdView.videoFirstFrame()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                BootAdView.videoPlaying(isPlaying)
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) BootAdView.videoLooped()
            }
        }
        exoPlayer.addListener(listener)

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> exoPlayer.pause()
                Lifecycle.Event.ON_RESUME -> exoPlayer.play()
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            timber.log.Timber.tag("BootAdTrace").i("video disposed")
            BootAdView.videoPlaying(false)
            exoPlayer.removeListener(listener)
            lifecycleOwner.lifecycle.removeObserver(observer)
            exoPlayer.release()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            factory = { ctx ->
                // Inflated for app:surface_type="texture_view": a SurfaceView here loses the
                // window's punch-through to the XServer's SurfaceView and renders black.
                (android.view.LayoutInflater.from(ctx).inflate(R.layout.boot_ad_player, null) as PlayerView).apply {
                    player = exoPlayer
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        if (showFallback) {
            CoilImage(
                imageModel = { fallbackImageUrl },
                imageOptions = ImageOptions(
                    contentScale = ContentScale.Crop,
                    contentDescription = null,
                ),
                modifier = Modifier.fillMaxSize(),
            )
        }

        IconButton(
            onClick = {
                soundOn = !soundOn
                exoPlayer.volume = if (soundOn) 1f else 0f
                BootAdView.videoSound(soundOn)
            },
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 12.dp, top = 12.dp)
                .background(Color.Black.copy(alpha = 0.45f), CircleShape),
        ) {
            Icon(
                imageVector = if (soundOn) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                contentDescription = if (soundOn) "Mute" else "Unmute",
                tint = Color.White,
            )
        }
    }
}

@Composable
private fun BootAdContent(
    ad: BootAdItem,
    onDismiss: ((optOut: Boolean) -> Unit)?,
    backdrop: String,
    statusText: String,
    progress: Float,
    shimmerPosition: Float,
    scrimColor: Color,
    onSkip: (() -> Unit)?,
) {
    val context = LocalContext.current
    val textShadow = Shadow(
        color = scrimColor.copy(alpha = 0.9f),
        offset = Offset(0f, 1f),
        blurRadius = 6f,
    )

    var showDismissSheet by remember(ad.campaignId) { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(12.dp),
        ) {
            if (ad.sponsored) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFFFFC107))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = null,
                        tint = Color.Black,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = stringResource(R.string.featured_badge),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.Black,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            } else {
                Text(
                    text = stringResource(R.string.boot_rec_badge),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier
                        .background(scrimColor.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
            if (onDismiss != null) {
                val closeInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = { showDismissSheet = true },
                    interactionSource = closeInteraction,
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                        .focusRing(closeInteraction, CircleShape, width = 2.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.boot_ad_close_cd),
                        tint = Color.White,
                    )
                }
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .widthIn(max = 520.dp)
                .padding(horizontal = 32.dp)
                .padding(bottom = 24.dp),
        ) {
            val cta = remember(ad) {
                ad.action?.let {
                    FeaturedCta(
                        label = when {
                            ad.sponsored -> it.localizedLabel(context)
                            ad.priceLabel != null -> context.getString(R.string.rec_buy_with_price, ad.priceLabel)
                            else -> context.getString(R.string.recommended_buy_button)
                        },
                        url = it.url,
                        primary = true,
                        type = it.type.uppercase(),
                        appId = it.appId ?: ad.appId,
                    )
                }
            }
            val quizQuestion = remember(ad.campaignId) {
                if (ad.template == BootAdRepository.TEMPLATE_QUIZ_CARD) {
                    ad.questions.filter { it.isPlayable() }.randomOrNull()
                } else {
                    null
                }
            }

            LaunchedEffect(ad.campaignId, backdrop) {
                BootAdView.cardRendered(ad, backdrop, cta?.type, quizQuestion != null)
            }

            if (quizQuestion != null) {
                BootQuizCard(
                    ad = ad,
                    question = quizQuestion,
                    cta = cta,
                    scrimColor = scrimColor,
                    textShadow = textShadow,
                )
                Spacer(modifier = Modifier.height(18.dp))
            } else {
                val title = ad.localizedTitle(context)
                if (title.isNotEmpty()) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontWeight = FontWeight.Bold,
                            shadow = textShadow,
                        ),
                        color = Color.White,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                }

                val body = ad.localizedBody(context)
                if (body.isNotEmpty()) {
                    Text(
                        text = body,
                        style = MaterialTheme.typography.bodyMedium.copy(shadow = textShadow),
                        color = Color.White.copy(alpha = 0.85f),
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                }

                if (cta != null) {
                    FeaturedCtaButton(
                        action = cta,
                        campaignId = ad.campaignId,
                        recSource = if (ad.sponsored) "boot_ad" else "boot_rec",
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                }
            }

            ProgressBar(
                progress = progress,
                shimmerPosition = shimmerPosition,
                modifier = Modifier
                    .fillMaxWidth(0.7f)
                    .height(4.dp),
            )

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall.copy(shadow = textShadow),
                color = Color.White.copy(alpha = 0.85f),
                textAlign = TextAlign.Center,
            )

            SplashSkipButton(onSkip = onSkip, modifier = Modifier.padding(top = 12.dp))
        }

        if (showDismissSheet && onDismiss != null) {
            BootAdDismissSheet(
                sponsored = ad.sponsored,
                scrimColor = scrimColor,
                onCloseOne = {
                    showDismissSheet = false
                    onDismiss(false)
                },
                onTurnOff = {
                    showDismissSheet = false
                    onDismiss(true)
                },
                onKeep = { showDismissSheet = false },
            )
        }
    }
}

// Never requests focus: a player pressing A while the game boots must not skip by accident.
@Composable
internal fun SplashSkipButton(
    onSkip: (() -> Unit)?,
    modifier: Modifier = Modifier,
    ink: Color = Color.White,
    ground: Color = Color.Black,
) {
    AnimatedVisibility(
        visible = onSkip != null,
        modifier = modifier,
        enter = fadeIn(tween(250)) + expandVertically(tween(250), expandFrom = Alignment.Top),
        exit = fadeOut(tween(200)) + shrinkVertically(tween(200), shrinkTowards = Alignment.Top),
    ) {
        val interaction = remember { MutableInteractionSource() }
        val focused by interaction.collectIsFocusedAsState()
        val shape = RoundedCornerShape(50)
        OutlinedButton(
            onClick = { onSkip?.invoke() },
            interactionSource = interaction,
            shape = shape,
            border = BorderStroke(1.dp, ink.copy(alpha = if (focused) 0.7f else 0.3f)),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = ground.copy(alpha = if (focused) 0.65f else 0.45f),
                contentColor = ink,
            ),
            contentPadding = PaddingValues(start = 18.dp, end = 12.dp),
            modifier = Modifier
                .height(36.dp)
                .focusRing(interaction, shape, width = 2.dp),
        ) {
            Text(
                text = stringResource(R.string.launch_skip),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Filled.SkipNext,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun BootAdDismissSheet(
    sponsored: Boolean,
    scrimColor: Color,
    onCloseOne: () -> Unit,
    onTurnOff: () -> Unit,
    onKeep: () -> Unit,
) {
    val closeFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { closeFocus.requestFocus() }
    }
    BackHandler(onBack = onKeep)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(scrimColor.copy(alpha = 0.6f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onKeep,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .widthIn(max = 360.dp)
                .padding(horizontal = 32.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(PluviaTheme.colors.surfacePanel)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .padding(horizontal = 24.dp, vertical = 20.dp),
        ) {
            Text(
                text = stringResource(if (sponsored) R.string.boot_ad_sheet_title_sponsored else R.string.boot_ad_sheet_title_rec),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(if (sponsored) R.string.boot_ad_sheet_body_sponsored else R.string.boot_ad_sheet_body_rec),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(20.dp))

            val closeInteraction = remember { MutableInteractionSource() }
            Button(
                onClick = onCloseOne,
                interactionSource = closeInteraction,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(closeFocus)
                    .focusRing(closeInteraction, RoundedCornerShape(12.dp), width = 2.dp),
            ) {
                Text(text = stringResource(R.string.boot_ad_close_one), fontWeight = FontWeight.SemiBold)
            }
            Spacer(modifier = Modifier.height(8.dp))

            val offInteraction = remember { MutableInteractionSource() }
            OutlinedButton(
                onClick = onTurnOff,
                interactionSource = offInteraction,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRing(offInteraction, RoundedCornerShape(12.dp), width = 2.dp),
            ) {
                Text(text = stringResource(if (sponsored) R.string.boot_ad_turn_off_sponsored else R.string.boot_ad_turn_off_rec))
            }
            Spacer(modifier = Modifier.height(4.dp))

            val keepInteraction = remember { MutableInteractionSource() }
            TextButton(
                onClick = onKeep,
                interactionSource = keepInteraction,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.focusRing(keepInteraction, RoundedCornerShape(12.dp), width = 2.dp),
            ) {
                Text(
                    text = stringResource(R.string.boot_ad_not_now),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                )
            }
        }
    }
}

@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BootQuizCard(
    ad: BootAdItem,
    question: BootQuizQuestion,
    cta: FeaturedCta?,
    scrimColor: Color,
    textShadow: Shadow,
) {
    val context = LocalContext.current
    var selected by remember(question) { mutableStateOf<Int?>(null) }
    var timedOut by remember(question) { mutableStateOf(false) }
    val totalMs = (question.timerSeconds.coerceIn(3, 60)) * 1000L
    var remainingMs by remember(question) { mutableStateOf(totalMs) }
    val resolved = selected != null || timedOut
    val won = selected == question.correctIndex

    LaunchedEffect(question, resolved) {
        if (resolved) return@LaunchedEffect
        val start = SystemClock.elapsedRealtime()
        while (true) {
            delay(50)
            val left = totalMs - (SystemClock.elapsedRealtime() - start)
            if (selected != null) return@LaunchedEffect
            if (left <= 0) {
                remainingMs = 0
                timedOut = true
                return@LaunchedEffect
            }
            remainingMs = left
        }
    }

    LaunchedEffect(resolved) {
        if (resolved) BootAdView.quizResolved(correct = won, timedOut = timedOut)
        if (resolved && PrefManager.usageAnalyticsEnabled) {
            PostHog.capture(
                event = "boot_quiz_answered",
                properties = mapOf(
                    "campaign_id" to ad.campaignId,
                    "correct" to won,
                    "timed_out" to timedOut,
                    "answer_index" to (selected ?: -1),
                    "time_left_ms" to remainingMs,
                ),
            )
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(scrimColor.copy(alpha = 0.55f))
            .padding(16.dp)
            .fillMaxWidth(),
    ) {
        val prompt = question.localizedPrompt(context)
        if (prompt.isNotEmpty()) {
            Text(
                text = prompt,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    shadow = textShadow,
                ),
                color = Color.White,
                textAlign = TextAlign.Center,
            )
        }
        if (question.code.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = question.code,
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                color = Color(0xFFB9F6CA),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.6f))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (!resolved) {
            LinearProgressIndicator(
                progress = { remainingMs.toFloat() / totalMs },
                color = if (remainingMs < totalMs / 4) Color(0xFFFF7043) else Color(0xFF80D8FF),
                trackColor = Color.White.copy(alpha = 0.15f),
                modifier = Modifier
                    .fillMaxWidth(0.6f)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp)),
            )
            Spacer(modifier = Modifier.height(12.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                question.options.forEachIndexed { index, option ->
                    OutlinedButton(
                        onClick = { if (!resolved) selected = index },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.5f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        Text(text = option, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                question.options.forEachIndexed { index, option ->
                    val chipColor = when {
                        index == question.correctIndex -> Color(0xFF66BB6A)
                        index == selected -> Color(0xFFEF5350)
                        else -> Color.White.copy(alpha = 0.25f)
                    }
                    Text(
                        text = option,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(chipColor.copy(alpha = 0.45f))
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            val fallback = if (won) {
                stringResource(R.string.boot_quiz_win_default)
            } else {
                stringResource(R.string.boot_quiz_lose_default, question.options[question.correctIndex])
            }
            val resultCopy = (if (won) question.localizedWinBody(context) else question.localizedLoseBody(context))
                .ifEmpty { fallback }
            Text(
                text = resultCopy,
                style = MaterialTheme.typography.bodyMedium.copy(shadow = textShadow),
                color = Color.White.copy(alpha = 0.9f),
                textAlign = TextAlign.Center,
            )
            if (cta != null) {
                Spacer(modifier = Modifier.height(12.dp))
                FeaturedCtaButton(
                    action = cta,
                    campaignId = ad.campaignId,
                    recSource = "boot_ad_quiz",
                )
            }
        }
    }
}

@Composable
private fun ProgressBar(
    progress: Float,
    shimmerPosition: Float,
    modifier: Modifier = Modifier,
) {
    val isIndeterminate = progress < 0f
    val actualProgress = if (isIndeterminate) 1f else progress.coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(2.dp))
            .background(PluviaTheme.colors.borderDefault.copy(alpha = 0.3f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(actualProgress)
                .clip(RoundedCornerShape(2.dp))
                .background(Color.White.copy(alpha = 0.9f)),
        )

        // Shimmer overlay
        if (isIndeterminate || progress > 0f) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(2.dp)),
            ) {
                val shimmerWidth = size.width * 0.3f
                val shimmerStart = (shimmerPosition * size.width) - shimmerWidth
                val shimmerEnd = shimmerStart + shimmerWidth

                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = 0.4f),
                            Color.Transparent,
                        ),
                        startX = shimmerStart,
                        endX = shimmerEnd,
                    ),
                )
            }
        }
    }
}


@Preview(name = "BootingSplash - Indeterminate")
@Composable
fun BootingSplashPreview() {
    PluviaTheme {
        BootingSplash(visible = true)
    }
}

@Preview(name = "BootingSplash - 50% Progress")
@Composable
fun BootingSplashProgressPreview() {
    PluviaTheme {
        BootingSplash(
            visible = true,
            text = "Loading game files...",
            progress = 0.5f,
        )
    }
}

@Preview(name = "BootingSplash - Sponsor card", device = "spec:width=1920px,height=1080px,dpi=440")
@Composable
fun BootingSplashAdPreview() {
    PluviaTheme {
        BootingSplash(
            visible = true,
            text = "Booting...",
            bootAd = BootAdItem(
                campaignId = "preview",
                imageUrl = "https://example.com/hero.jpg",
                title = mapOf("en" to "Whisk"),
                body = mapOf("en" to "A two-player platformer about shared movement."),
                action = app.gamenative.data.FeaturedAction(
                    type = "WISHLIST",
                    url = "https://example.com",
                    store = "Steam",
                ),
            ),
        )
    }
}

@Preview(name = "BootingSplash - Dark", device = "spec:width=1920px,height=1080px,dpi=440")
@Composable
fun BootingSplashLandscapePreview() {
    PluviaTheme {
        BootingSplash(
            visible = true,
            text = "Preparing container...",
            progress = -1f,
        )
    }
}

@Preview(name = "BootingSplash - Skip button")
@Composable
private fun SplashSkipButtonPreview() {
    PluviaTheme {
        Box(
            modifier = Modifier
                .background(Color(0xFF101418))
                .padding(24.dp),
        ) {
            SplashSkipButton(onSkip = {})
        }
    }
}
