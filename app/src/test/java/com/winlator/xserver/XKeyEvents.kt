package com.winlator.xserver

import com.winlator.xconnector.XOutputStream
import com.winlator.xconnector.XStreamLock
import com.winlator.xserver.events.Event
import java.nio.ByteOrder

/**
 * An X server with one focused window under the pointer and a client listening for its key events, which records the
 * events the client is sent.
 */
class XKeyEvents {
    val server = XServer(ScreenInfo(640, 480), false)
    private val output = RecordingOutput()

    init {
        val client = connect(output)
        val window = server.windowManager.createWindow(
            client.resourceIDBase + 42, server.windowManager.rootWindow, 0, 0, 200, 200,
            WindowAttributes.WindowClass.INPUT_ONLY, null, 0, client,
        )
        client.setEventListenerForWindow(window, Bitmask((Event.KEY_PRESS or Event.KEY_RELEASE).toLong()))
        server.windowManager.mapWindow(window)
        server.windowManager.setFocus(window, WindowManager.FocusRevertTo.NONE)
        server.pointer.setPosition(10, 10)
    }

    /** An event as the client gets it: MappingNotify carries the first remapped keycode, key events their keycode. */
    data class Received(val type: String, val keycode: Int)

    /** An event with the key-and-button mask of a key event, 0 for other events. */
    data class WithState(val event: Received, val state: Int)

    /** The events sent since the last call. */
    fun take(): List<Received> = takeWithState().map { it.event }

    /** The events sent since the last call, with their state. */
    fun takeWithState(): List<WithState> = output.take()

    /** Connects another client, past connection setup, that selects no events; returns what takes the events it gets. */
    fun connectClient(): () -> List<Received> {
        val other = RecordingOutput()
        connect(other)
        return { other.take().map { it.event } }
    }

    /** The keysyms the keymap holds for a keycode: both of the first group, or of the group given. */
    fun keysyms(keycode: Int, group: Int = 0): List<Int> {
        val index = (keycode - Keyboard.MIN_KEYCODE) * Keyboard.KEYSYMS_PER_KEYCODE + group * 2
        return listOf(server.keyboard.keysyms[index], server.keyboard.keysyms[index + 1])
    }

    private fun connect(output: RecordingOutput): XClient {
        val client = XClient(server, null, output)
        client.setAuthenticated(true)
        return client
    }

    private class RecordingOutput : XOutputStream(64 * 1024) {
        init {
            setByteOrder(ByteOrder.LITTLE_ENDIAN)
        }

        override fun lock(): XStreamLock = XStreamLock {}

        fun take(): List<WithState> {
            val events = (0 until buffer.position() / 32).map { i ->
                val code = buffer.get(i * 32).toInt()
                val detail = buffer.get(i * 32 + 1).toInt() and 0xff
                when (code) {
                    MAPPING_NOTIFY -> WithState(Received("MappingNotify", buffer.get(i * 32 + 5).toInt() and 0xff), 0)
                    KEY_PRESS -> WithState(Received("KeyPress", detail), buffer.getShort(i * 32 + 28).toInt() and 0xffff)
                    KEY_RELEASE -> WithState(Received("KeyRelease", detail), buffer.getShort(i * 32 + 28).toInt() and 0xffff)
                    else -> WithState(Received("event $code", detail), 0)
                }
            }
            buffer.clear()
            return events
        }
    }

    private companion object {
        const val KEY_PRESS = 2
        const val KEY_RELEASE = 3
        const val MAPPING_NOTIFY = 34
    }
}
