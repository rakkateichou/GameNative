package app.gamenative.launch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchCurtainTest {
    @Test
    fun `the booting splash takes over from the curtain`() {
        assertEquals(LaunchCurtain.Next.HAND_TO_SPLASH, LaunchCurtain.next(splashShowing = true, launchStepShowing = false, dialogShowing = false))
        assertEquals(LaunchCurtain.Next.HAND_TO_SPLASH, LaunchCurtain.next(splashShowing = true, launchStepShowing = true, dialogShowing = false))
    }

    @Test
    fun `a launch step or a launch dialog keeps the curtain`() {
        assertEquals(LaunchCurtain.Next.KEEP, LaunchCurtain.next(splashShowing = false, launchStepShowing = true, dialogShowing = false))
        // a cloud save conflict or "not installed" shows over the game's art, not over the library
        assertEquals(LaunchCurtain.Next.KEEP, LaunchCurtain.next(splashShowing = false, launchStepShowing = false, dialogShowing = true))
    }

    @Test
    fun `a launch that shows nothing lifts the curtain`() {
        assertEquals(LaunchCurtain.Next.LIFT_IF_STILL_IDLE, LaunchCurtain.next(splashShowing = false, launchStepShowing = false, dialogShowing = false))
    }

    @Test
    fun `the curtain shows the step instead of the loading dialog`() {
        assertFalse(LaunchCurtain.loadingDialogVisible(loadingStepShowing = true, curtainUp = true))
        assertTrue(LaunchCurtain.loadingDialogVisible(loadingStepShowing = true, curtainUp = false))
        assertFalse(LaunchCurtain.loadingDialogVisible(loadingStepShowing = false, curtainUp = false))
    }

    @Test
    fun `a launch step shows how much of it is done`() {
        assertEquals("Downloading saves (42%)", LaunchCurtain.stepText("Downloading saves", 0.42f))
        assertEquals("Connecting to Steam", LaunchCurtain.stepText("Connecting to Steam", -1f))
        assertEquals("Connecting to Steam", LaunchCurtain.stepText("Connecting to Steam", 0f))
        assertEquals("Downloading saves", LaunchCurtain.stepText("Downloading saves", 1f))
    }

    @Test
    fun `a launch from another app waits for the game's window`() {
        assertTrue(LaunchCurtain.waitsForGameWindow(hasBootCard = false, launchedFromAnotherApp = true))
        assertTrue(LaunchCurtain.waitsForGameWindow(hasBootCard = true, launchedFromAnotherApp = false))
        assertFalse(LaunchCurtain.waitsForGameWindow(hasBootCard = false, launchedFromAnotherApp = false))
    }
}
