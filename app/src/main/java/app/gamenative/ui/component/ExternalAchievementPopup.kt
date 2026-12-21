package app.gamenative.ui.component

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.gamenative.PrefManager
import app.gamenative.service.AchievementSoundPlayer
import app.gamenative.theme.ThemeManager
import app.gamenative.ui.theme.buildColorScheme
import app.gamenative.ui.util.AchievementNotification
import kotlinx.coroutines.delay
import timber.log.Timber

/**
 * The achievement popup over another app. A native port's unlocks arrive while the game is in front, not GameNative,
 * so [AchievementOverlay] can't show them. This is a small window of its own on the main display, in the corner the
 * achievement settings name, with the same card and sound. It takes neither focus nor touches and is no activity,
 * so the game stays the app in front (Cocoon's play time goes by that too). Several unlocks show one after another.
 *
 * Needs "display over other apps" (SYSTEM_ALERT_WINDOW); without it nothing shows.
 */
object ExternalAchievementPopup {
    internal const val SHOWN_MS = 4000L
    internal const val SLIDE_MS = 500L

    private val main = Handler(Looper.getMainLooper())

    // Main thread only
    private val queue = ArrayDeque<AchievementNotification>()
    private var popup: Popup? = null

    private class Popup(val view: ComposeView, val owner: OverlayOwner, val sound: AchievementSoundPlayer?)

    fun show(context: Context, notifications: List<AchievementNotification>) {
        if (notifications.isEmpty() || !PrefManager.achievementShowNotification) return
        val app = context.applicationContext
        main.post {
            if (!Settings.canDrawOverlays(app)) {
                Timber.tag("achievements").w("No popup for %d unlocks: not allowed to display over other apps", notifications.size)
                return@post
            }
            queue.addAll(notifications)
            if (popup == null) open(app)
        }
    }

    private fun open(app: Context) {
        val owner = OverlayOwner()
        val sound = if (PrefManager.achievementPlaySound) AchievementSoundPlayer(app) else null
        val position = PrefManager.achievementNotificationPosition
        val view = ComposeView(app).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent {
                PopupContent(
                    fromLeft = position in setOf("top_left", "bottom_left"),
                    next = { queue.removeFirstOrNull() },
                    shown = { sound?.play() },
                    done = { main.post(::close) },
                )
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = gravity(position)
            title = "GameNative achievement"
        }
        try {
            owner.resume()
            app.getSystemService(WindowManager::class.java).addView(view, params)
            popup = Popup(view, owner, sound)
        } catch (e: Exception) {
            Timber.tag("achievements").w(e, "Achievement popup could not be shown")
            owner.destroy()
            sound?.release()
            queue.clear()
        }
    }

    /** After the last card; one that came in meanwhile gets a window of its own. */
    private fun close() {
        val shown = popup ?: return
        popup = null
        try {
            shown.view.context.getSystemService(WindowManager::class.java).removeView(shown.view)
        } catch (e: Exception) {
            Timber.tag("achievements").w(e, "Achievement popup could not be removed")
        }
        shown.owner.destroy()
        main.postDelayed({ shown.sound?.release() }, 2000)
        if (queue.isNotEmpty()) open(shown.view.context)
    }

    internal fun gravity(position: String): Int = when (position) {
        "top_left" -> Gravity.TOP or Gravity.START
        "top_right" -> Gravity.TOP or Gravity.END
        "bottom_left" -> Gravity.BOTTOM or Gravity.START
        else -> Gravity.BOTTOM or Gravity.END
    }
}

@Composable
private fun PopupContent(
    fromLeft: Boolean,
    next: () -> AchievementNotification?,
    shown: () -> Unit,
    done: () -> Unit,
) {
    var current by remember { mutableStateOf<AchievementNotification?>(null) }
    var visible by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            current = next() ?: break
            visible = true
            shown()
            delay(ExternalAchievementPopup.SHOWN_MS)
            visible = false
            delay(ExternalAchievementPopup.SLIDE_MS)
        }
        done()
    }

    // Not PluviaTheme: that one styles an activity's window, and this window has none
    val colors = remember { buildColorScheme(ThemeManager.activeSpec.value) }
    MaterialTheme(colorScheme = colors) {
        AnimatedVisibility(
            visible = visible,
            enter = slideInHorizontally(initialOffsetX = { if (fromLeft) -it else it }) + fadeIn(),
            exit = slideOutHorizontally(targetOffsetX = { if (fromLeft) -it else it }) + fadeOut(),
        ) {
            current?.let { notification ->
                Box(modifier = Modifier.padding(16.dp)) {
                    AchievementNotificationContent(notification)
                }
            }
        }
    }
}

/** What Compose needs from a window's owner, for a window that belongs to no activity. */
private class OverlayOwner : SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

    fun resume() {
        savedState.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun destroy() {
        if (registry.currentState != Lifecycle.State.INITIALIZED) registry.currentState = Lifecycle.State.DESTROYED
    }
}
