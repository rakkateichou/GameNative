package app.gamenative.ui.screen.xserver

import android.view.MotionEvent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PointerCaptureTest {

    @Test
    fun capturesOutsideTouchscreenMode_asBefore() {
        assertTrue(shouldCapturePointer(touchscreenMode = false, disableMouseInput = false, mouseMoved = false))
        assertTrue(shouldCapturePointer(touchscreenMode = false, disableMouseInput = false, mouseMoved = true))
    }

    @Test
    fun touchscreenMode_capturesOnceAMouseMoves() {
        // Uncaptured, a mouse moved Android's pointer but not the game's cursor, and could pull down the status bar.
        assertTrue(shouldCapturePointer(touchscreenMode = true, disableMouseInput = false, mouseMoved = true))
        // Device scans and gamepad motion don't take the pointer in touchscreen mode.
        assertFalse(shouldCapturePointer(touchscreenMode = true, disableMouseInput = false, mouseMoved = false))
    }

    @Test
    fun touchscreenMode_leavesTheMouseAloneWithMouseInputDisabled() {
        assertFalse(shouldCapturePointer(touchscreenMode = true, disableMouseInput = true, mouseMoved = true))
    }

    @Test
    fun touchscreenMode_respectsTheCaptureSetting() {
        // With "capture pointer on external mouse" off the game view has no captured-pointer listener: capturing
        // would leave the mouse dead.
        assertFalse(
            shouldCapturePointer(touchscreenMode = true, disableMouseInput = false, mouseMoved = true, captureOnExternalMouse = false),
        )
    }

    @Test
    fun mouseMotion_isHoverOrScrollFromAMouse() {
        assertTrue(isMouseMotion(fromMouse = true, action = MotionEvent.ACTION_HOVER_MOVE))
        assertTrue(isMouseMotion(fromMouse = true, action = MotionEvent.ACTION_HOVER_ENTER))
        assertTrue(isMouseMotion(fromMouse = true, action = MotionEvent.ACTION_SCROLL))
        // A button press arrives together with a touch-style DOWN; capturing in the middle of it could strand the button.
        assertFalse(isMouseMotion(fromMouse = true, action = MotionEvent.ACTION_BUTTON_PRESS))
        assertFalse(isMouseMotion(fromMouse = true, action = MotionEvent.ACTION_HOVER_EXIT))
        // Joysticks, styluses and touchpads aren't mice.
        assertFalse(isMouseMotion(fromMouse = false, action = MotionEvent.ACTION_HOVER_MOVE))
        assertFalse(isMouseMotion(fromMouse = false, action = MotionEvent.ACTION_SCROLL))
    }
}
