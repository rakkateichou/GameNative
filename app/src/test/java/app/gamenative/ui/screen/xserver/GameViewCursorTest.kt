package app.gamenative.ui.screen.xserver

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GameViewCursorTest {

    @Test
    fun drawsCursor_outsideTouchscreenMode() {
        assertTrue(gameViewDrawsCursor(disableMouseInput = false, touchscreenMode = false, showCursorInTouchscreenMode = false))
    }

    @Test
    fun drawsCursor_inTouchscreenModeOnlyWhenAskedTo() {
        // Touchscreen mode with the cursor shown: Android's pointer would be a second cursor, so it is hidden.
        assertTrue(gameViewDrawsCursor(disableMouseInput = false, touchscreenMode = true, showCursorInTouchscreenMode = true))
        // Touchscreen mode without it: Android's pointer is the only cursor a mouse user gets, so it stays.
        assertFalse(gameViewDrawsCursor(disableMouseInput = false, touchscreenMode = true, showCursorInTouchscreenMode = false))
    }

    @Test
    fun noCursor_withMouseInputDisabled() {
        assertFalse(gameViewDrawsCursor(disableMouseInput = true, touchscreenMode = false, showCursorInTouchscreenMode = false))
        assertFalse(gameViewDrawsCursor(disableMouseInput = true, touchscreenMode = true, showCursorInTouchscreenMode = true))
    }
}
