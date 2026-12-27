package app.gamenative.launch

/**
 * A launch from another app (a launcher such as Cocoon) opens on the booting splash, not on the library:
 * from its first frame the splash covers the library, the steps before the game boots ("Connecting to
 * Steam", the cloud save sync) show their message on it instead of as a dialog over the library, and the
 * splash stays up until the game's own window maps rather than lifting at Wine's empty desktop.
 *
 * Before the booting splash itself is up, that cover is the "curtain"; once the splash shows, it takes over
 * and the curtain is done.
 */
object LaunchCurtain {
    /**
     * Between two launch steps nothing of the launch may be on screen for a moment. A launch that stays
     * like that this long has ended without booting the game (an error the user dismissed, a cancelled
     * prompt), and the curtain lifts.
     */
    const val IDLE_LIFT_MS = 800L

    /**
     * How long the splash waits for the game's own window after Wine's desktop window maps. The game exe
     * watch normally ends the wait sooner; this covers games it can't follow.
     */
    const val GAME_WINDOW_WAIT_MS = 30_000L

    enum class Next {
        /** A launch step or a dialog of the launch is up: the curtain stays. */
        KEEP,

        /** The booting splash is up: it covers the library from here, so the curtain is done. */
        HAND_TO_SPLASH,

        /** Nothing of the launch is up: lift the curtain unless something shows within [IDLE_LIFT_MS]. */
        LIFT_IF_STILL_IDLE,
    }

    fun next(splashShowing: Boolean, launchStepShowing: Boolean, dialogShowing: Boolean): Next = when {
        splashShowing -> Next.HAND_TO_SPLASH
        launchStepShowing || dialogShowing -> Next.KEEP
        else -> Next.LIFT_IF_STILL_IDLE
    }

    /** The loading dialog stays hidden while the curtain shows its step. */
    fun loadingDialogVisible(loadingStepShowing: Boolean, curtainUp: Boolean): Boolean = loadingStepShowing && !curtainUp

    /** A launch step on the splash, with how much of it is done as its detail. [progress] is 0..1, negative if unknown. */
    fun stepText(message: String, progress: Float): String =
        if (progress > 0f && progress < 1f) "$message (${(progress * 100).toInt()}%)" else message

    /**
     * Whether the booting splash waits for the game's own window before it lifts. A boot card always made it
     * wait; a launch from another app does too, so the launcher hands straight over to the game.
     */
    fun waitsForGameWindow(hasBootCard: Boolean, launchedFromAnotherApp: Boolean): Boolean =
        hasBootCard || launchedFromAnotherApp
}
