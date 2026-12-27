package app.gamenative.launch

import android.view.KeyEvent
import androidx.activity.OnBackPressedDispatcher

/**
 * Back while the booting splash covers the app. The splash has no back button of its own: the device's Back aborts
 * the launch.
 *
 * The splash's back handlers have this dispatcher to themselves. On the activity's, the newest handler wins, and that
 * is one of the screens behind the splash: Back then closed the game's screen unseen and left the splash up for good.
 */
object SplashBack {
    val dispatcher = OnBackPressedDispatcher(null)

    private var pressIsForSplash = false

    /** @return whether the splash took it; if not, Back means what it always does. */
    fun press(): Boolean {
        if (!dispatcher.hasEnabledCallbacks()) return false
        dispatcher.onBackPressed()
        return true
    }

    /**
     * A press belongs to the splash, or not, from the moment the key goes down until it's let go.
     *
     * A controller's B must not abort the launch, but Android sends a Back in its place whenever nothing handles the B;
     * that one is only kept from the screens behind the splash.
     *
     * @return whether the key was for the splash
     */
    fun onKey(keyCode: Int, action: Int, flags: Int, repeatCount: Int = 0): Boolean {
        if (keyCode != KeyEvent.KEYCODE_BACK) return false
        if (action == KeyEvent.ACTION_DOWN && repeatCount == 0) pressIsForSplash = dispatcher.hasEnabledCallbacks()
        val forSplash = pressIsForSplash
        if (action == KeyEvent.ACTION_UP) {
            pressIsForSplash = false
            if (forSplash && flags and (KeyEvent.FLAG_FALLBACK or KeyEvent.FLAG_CANCELED) == 0) press()
        }
        return forSplash
    }
}
