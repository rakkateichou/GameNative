package com.winlator.xserver

import android.app.Application
import android.view.KeyEvent
import com.winlator.xserver.XKeyEvents.Received
import com.winlator.xserver.XKeyEvents.WithState
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A hardware keyboard's key types the characters of the layout Android has for the keyboard, e.g. Russian, but keeps
 * its US keycode: Wine works out virtual-key codes and scancodes from the first group of keysyms, so those stay where
 * game controls expect them, and the layout goes on the second group, which Mod5 (Mode_switch) selects.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], shadows = [InputDeviceManagerButtonReleaseTest.HeadlessDrawable::class])
class HardwareKeyboardLayoutTest {
    private val x = XKeyEvents()
    private val russian = Keyboard.layoutKeysyms(TestLayouts.RUSSIAN)
    private val w = XKeycode.KEY_W.id.toInt()
    private val shift = XKeycode.KEY_SHIFT_L.id.toInt()
    private val mod5 = Keyboard.MOD5_FLAG

    private fun press(key: XKeycode, layout: IntArray?) = x.server.injectKeyboardKey(key, true, layout)

    private fun release(key: XKeycode, layout: IntArray?) = x.server.injectKeyboardKey(key, false, layout)

    private fun unicode(c: Char) = 0x01000000 or c.code

    @Test
    fun `a US layout puts nothing on the keymap`() {
        assertNull(Keyboard.layoutKeysyms(TestLayouts.US))
    }

    @Test
    fun `a layout's characters go on the second group and the first keeps the US ones`() {
        press(XKeycode.KEY_W, russian)

        assertEquals(listOf('w'.code, 'W'.code), x.keysyms(w))
        assertEquals(listOf(unicode('ц'), unicode('Ц')), x.keysyms(w, group = 1))
        assertEquals(listOf(unicode('ё'), unicode('Ё')), x.keysyms(XKeycode.KEY_GRAVE.id.toInt(), group = 1))
        assertEquals(listOf('3'.code, unicode('№')), x.keysyms(XKeycode.KEY_3.id.toInt(), group = 1))
        assertEquals(listOf('.'.code, ','.code), x.keysyms(XKeycode.KEY_SLASH.id.toInt(), group = 1))
        assertEquals(listOf('/'.code, '?'.code), x.keysyms(XKeycode.KEY_SLASH.id.toInt()))
        assertEquals(listOf(Keyboard.MODE_SWITCH_KEYSYM, 0), x.keysyms(Keyboard.MODE_SWITCH_KEYCODE.toInt() and 0xff))
    }

    @Test
    fun `a key with a layout keeps its keycode and its events carry Mod5`() {
        press(XKeycode.KEY_W, russian)
        release(XKeycode.KEY_W, russian)

        assertEquals(
            listOf(
                WithState(Received("MappingNotify", Keyboard.MIN_KEYCODE.toInt()), 0),
                WithState(Received("KeyPress", w), mod5),
                WithState(Received("KeyRelease", w), mod5),
            ),
            x.takeWithState(),
        )
    }

    @Test
    fun `the keymap changes once for a layout`() {
        press(XKeycode.KEY_W, russian)
        release(XKeycode.KEY_W, russian)
        x.take()

        press(XKeycode.KEY_Q, Keyboard.layoutKeysyms(TestLayouts.RUSSIAN))

        assertEquals(listOf(WithState(Received("KeyPress", XKeycode.KEY_Q.id.toInt()), mod5)), x.takeWithState())
    }

    /** MappingNotify goes to every client, as the protocol has it: each Wine thread has a connection of its own. */
    @Test
    fun `every client is told the keymap changed`() {
        val other = x.connectClient()

        press(XKeycode.KEY_W, russian)

        assertEquals(listOf(Received("MappingNotify", Keyboard.MIN_KEYCODE.toInt())), other())
    }

    @Test
    fun `Shift with a layout`() {
        press(XKeycode.KEY_SHIFT_L, russian)
        press(XKeycode.KEY_W, russian)

        assertEquals(
            listOf(
                WithState(Received("MappingNotify", Keyboard.MIN_KEYCODE.toInt()), 0),
                WithState(Received("KeyPress", shift), mod5),
                WithState(Received("KeyPress", w), mod5 or 1),
            ),
            x.takeWithState(),
        )
    }

    /** On-screen controls, the soft keyboard and IME text type the keymap's own characters, keeping the layout on it. */
    @Test
    fun `keys from elsewhere type without the layout`() {
        press(XKeycode.KEY_W, russian)
        release(XKeycode.KEY_W, russian)
        x.take()

        x.server.injectKeyPress(XKeycode.KEY_W)
        x.server.injectKeyRelease(XKeycode.KEY_W)
        press(XKeycode.KEY_W, russian)

        assertEquals(
            listOf(
                WithState(Received("KeyPress", w), 0),
                WithState(Received("KeyRelease", w), 0),
                WithState(Received("KeyPress", w), mod5),
            ),
            x.takeWithState(),
        )
    }

    @Test
    fun `the soft keyboard types without the layout`() {
        press(XKeycode.KEY_W, russian)
        release(XKeycode.KEY_W, russian)
        x.take()

        Keyboard(x.server).onVirtualKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_W))

        assertEquals(listOf(WithState(Received("KeyPress", w), 0)), x.takeWithState())
    }

    @Test
    fun `text types without the layout`() {
        press(XKeycode.KEY_W, russian)
        release(XKeycode.KEY_W, russian)
        x.take()

        x.server.injectCharacter('w'.code)
        x.server.injectCharacter('п'.code)

        val events = x.takeWithState()
        assertEquals(listOf(0, 0, 0, 0), events.filter { it.event.type.startsWith("Key") }.map { it.state })
    }

    @Test
    fun `a keyboard with a US layout takes the layout off the keymap`() {
        val keymap = x.server.keyboard.keysyms.copyOf()
        press(XKeycode.KEY_W, russian)
        release(XKeycode.KEY_W, russian)
        x.take()

        press(XKeycode.KEY_W, null)

        assertEquals(
            listOf(
                WithState(Received("MappingNotify", Keyboard.MIN_KEYCODE.toInt()), 0),
                WithState(Received("KeyPress", w), 0),
            ),
            x.takeWithState(),
        )
        assertArrayEquals(keymap, x.server.keyboard.keysyms)
    }

    @Test
    fun `a key the layout has no character for keeps its US keysyms`() {
        val layout = Keyboard.layoutKeysyms(TestLayouts.only(KeyEvent.KEYCODE_W to intArrayOf('ц'.code, 'Ц'.code)))
        assertNotNull(layout)

        press(XKeycode.KEY_W, layout)

        assertEquals(listOf(unicode('ц'), unicode('Ц')), x.keysyms(w, group = 1))
        assertEquals(listOf('q'.code, 'Q'.code), x.keysyms(XKeycode.KEY_Q.id.toInt(), group = 1))
    }

    @Test
    fun `dead keys get dead keysyms`() {
        val layout = Keyboard.layoutKeysyms(
            TestLayouts.only(
                KeyEvent.KEYCODE_GRAVE to intArrayOf(TestLayouts.deadKey(0x0302), '°'.code),
                KeyEvent.KEYCODE_EQUALS to intArrayOf(TestLayouts.deadKey(0x0301), TestLayouts.deadKey(0x0300)),
            ),
        )

        press(XKeycode.KEY_W, layout)

        assertEquals(listOf(0xfe52, 0xb0), x.keysyms(XKeycode.KEY_GRAVE.id.toInt(), group = 1))
        assertEquals(listOf(0xfe51, 0xfe50), x.keysyms(XKeycode.KEY_EQUAL.id.toInt(), group = 1))
    }

    /** Gamescope's seat takes evdev key codes and has a keymap of its own. */
    @Test
    fun `in Gamescope mode a key goes out as it is`() {
        val keymap = x.server.keyboard.keysyms.copyOf()
        val calls = mutableListOf<String>()
        x.server.setInputEventSink(object : XServer.InputEventSink {
            override fun pointerMove(x: Int, y: Int) {}
            override fun pointerMoveDelta(dx: Int, dy: Int) {}
            override fun pointerButton(button: Pointer.Button, pressed: Boolean) {}
            override fun keyPress(xKeycode: XKeycode, keysym: Int) { calls += "keyPress $xKeycode" }
            override fun keyRelease(xKeycode: XKeycode) { calls += "keyRelease $xKeycode" }
            override fun text(text: String) { calls += "text $text" }
        })

        press(XKeycode.KEY_W, russian)
        release(XKeycode.KEY_W, russian)

        assertEquals(listOf("keyPress KEY_W", "keyRelease KEY_W"), calls)
        assertEquals(emptyList<Received>(), x.take())
        assertArrayEquals(keymap, x.server.keyboard.keysyms)
    }
}
