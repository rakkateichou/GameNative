package app.gamenative.launch

import android.view.KeyEvent
import androidx.activity.OnBackPressedCallback
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SplashBackTest {
    private var aborts = 0
    private val splash = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            aborts++
        }
    }

    @Before
    fun showSplash() = SplashBack.dispatcher.addCallback(splash)

    @After
    fun hideSplash() = splash.remove()

    private fun down(flags: Int = 0, repeat: Int = 0, key: Int = KeyEvent.KEYCODE_BACK) =
        SplashBack.onKey(key, KeyEvent.ACTION_DOWN, flags, repeat)

    private fun up(flags: Int = 0, key: Int = KeyEvent.KEYCODE_BACK) = SplashBack.onKey(key, KeyEvent.ACTION_UP, flags)

    @Test
    fun `the device's Back aborts once, however long it is held`() {
        assertTrue(down())
        assertTrue(down(repeat = 1))
        assertEquals(0, aborts)
        assertTrue(up())
        assertEquals(1, aborts)
    }

    @Test
    fun `a B press that comes back as Back neither aborts nor reaches the screens behind`() {
        assertTrue(down(KeyEvent.FLAG_FALLBACK))
        assertTrue(up(KeyEvent.FLAG_FALLBACK))
        assertEquals(0, aborts)
    }

    @Test
    fun `without the splash Back is not for it`() {
        splash.isEnabled = false
        assertFalse(down())
        assertFalse(up())
        assertFalse(SplashBack.press())
        assertEquals(0, aborts)
    }

    @Test
    fun `a press started on the splash doesn't end in the game`() {
        assertTrue(down())
        splash.isEnabled = false
        assertTrue(up())
        assertEquals(0, aborts)
    }

    @Test
    fun `a press started before the splash doesn't abort`() {
        splash.isEnabled = false
        assertFalse(down())
        splash.isEnabled = true
        assertFalse(up())
        assertEquals(0, aborts)
    }

    @Test
    fun `other keys are not for the splash`() {
        assertFalse(down(key = KeyEvent.KEYCODE_BUTTON_B))
        assertFalse(up(key = KeyEvent.KEYCODE_BUTTON_B))
    }
}
