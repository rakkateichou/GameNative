package com.winlator.xserver.requests

import android.app.Application
import com.winlator.xconnector.XInputStream
import com.winlator.xconnector.XOutputStream
import com.winlator.xconnector.XStreamLock
import com.winlator.xserver.InputDeviceManagerButtonReleaseTest
import com.winlator.xserver.Keyboard
import com.winlator.xserver.ScreenInfo
import com.winlator.xserver.TestLayouts
import com.winlator.xserver.XClient
import com.winlator.xserver.XKeycode
import com.winlator.xserver.XServer
import com.winlator.xserver.errors.BadValue
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], shadows = [InputDeviceManagerButtonReleaseTest.HeadlessDrawable::class])
class GetKeyboardMappingTest {
    private val server = XServer(ScreenInfo(640, 480), false)
    private val output = RecordingOutput()
    private val client = XClient(server, null, output)

    private fun request(firstKeycode: Int, count: Int) =
        KeyboardRequests.getKeyboardMapping(client, RequestInput(firstKeycode, count, 0, 0), output)

    private fun replyKeysym(index: Int) = output.buffer.getInt(32 + 4 * index)

    /** Xlib and Wine read keysyms-per-keycode × count keysyms; a shorter reply leaves them reading past it. */
    @Test
    fun `replies with both keysyms of each keycode asked for`() {
        request(XKeycode.KEY_A.id.toInt(), 2)

        assertEquals(2, output.buffer.get(1).toInt())
        assertEquals("reply length: 2 keycodes × 2 keysyms", 4, output.buffer.getInt(4))
        assertEquals(listOf('a', 'A', 's', 'S').map { it.code }, (0 until 4).map(::replyKeysym))
        assertEquals(32 + 4 * 4, output.buffer.position())
    }

    /** Clients ask for MIN_KEYCODE..MAX_KEYCODE, the range the connection setup reports. */
    @Test
    fun `covers every keycode the server reports`() {
        server.keyboard.setKeysyms(200.toByte(), 0x0100043f, 0x0100041f)

        request(Keyboard.MIN_KEYCODE.toInt(), Keyboard.KEYS_COUNT.toInt())

        assertEquals(Keyboard.KEYS_COUNT * 2, output.buffer.getInt(4))
        assertEquals(0x0100043f, replyKeysym((200 - 8) * 2))
        assertEquals(0x0100041f, replyKeysym((200 - 8) * 2 + 1))
        assertEquals(0, replyKeysym((255 - 8) * 2 + 1))
    }

    /** Xlib takes a key's keysyms in the second group from the third and fourth: a layout's characters go there. */
    @Test
    fun `replies with both groups while a hardware keyboard's layout is on the keymap`() {
        server.injectKeyboardKey(XKeycode.KEY_W, true, Keyboard.layoutKeysyms(TestLayouts.RUSSIAN))

        request(XKeycode.KEY_Q.id.toInt(), 2)

        assertEquals(4, output.buffer.get(1).toInt())
        assertEquals("reply length: 2 keycodes × 4 keysyms", 8, output.buffer.getInt(4))
        assertEquals(
            listOf('q'.code, 'Q'.code, 0x01000439, 0x01000419, 'w'.code, 'W'.code, 0x01000446, 0x01000426),
            (0 until 8).map(::replyKeysym),
        )
        assertEquals(32 + 4 * 8, output.buffer.position())
    }

    @Test
    fun `replies with one group again once the layout is off the keymap`() {
        server.injectKeyboardKey(XKeycode.KEY_W, true, Keyboard.layoutKeysyms(TestLayouts.RUSSIAN))
        server.injectKeyboardKey(XKeycode.KEY_W, false, null)

        request(XKeycode.KEY_Q.id.toInt(), 2)

        assertEquals(2, output.buffer.get(1).toInt())
        assertEquals(listOf('q', 'Q', 'w', 'W').map { it.code }, (0 until 4).map(::replyKeysym))
    }

    /** Mod5 holds the keycode that carries Mode_switch while a layout is on, which makes Xlib type the second group. */
    @Test
    fun `the modifier map puts the Mode_switch keycode on Mod5`() {
        KeyboardRequests.getModifierMapping(client, RequestInput(), output)

        assertEquals("one keycode per modifier", 1, output.buffer.get(1).toInt())
        assertEquals(2, output.buffer.getInt(4))
        assertEquals(
            listOf(0, 0, 0, 0, 0, 0, 0, Keyboard.MODE_SWITCH_KEYCODE.toInt() and 0xff),
            (0 until 8).map { output.buffer.get(32 + it).toInt() and 0xff },
        )
        assertEquals(40, output.buffer.position())
    }

    @Test(expected = BadValue::class)
    fun `rejects keycodes past the last one`() {
        request(250, 10)
    }

    /** A request body as the request handler leaves it: the bytes after the request header. */
    private class RequestInput(vararg bytes: Int) : XInputStream(0) {
        private val data = ByteBuffer.wrap(ByteArray(bytes.size) { bytes[it].toByte() })

        override fun readByte(): Byte = data.get()

        override fun readUnsignedByte(): Int = data.get().toInt() and 0xff

        override fun skip(length: Int) {
            data.position(data.position() + length)
        }
    }

    private class RecordingOutput : XOutputStream(4096) {
        init {
            setByteOrder(ByteOrder.LITTLE_ENDIAN)
        }

        override fun lock(): XStreamLock = XStreamLock {}
    }
}
