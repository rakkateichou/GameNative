package com.winlator.xserver

import android.view.KeyCharacterMap
import android.view.KeyEvent

/** Keyboard layouts as Android's KeyCharacterMap.get gives their characters: a key's without and with Shift. */
object TestLayouts {
    private val US_KEYS: Map<Int, String> = buildMap {
        put(KeyEvent.KEYCODE_GRAVE, "`~")
        "1!2@3#4$5%6^7&8*9(".chunked(2).forEachIndexed { i, keys -> put(KeyEvent.KEYCODE_1 + i, keys) }
        put(KeyEvent.KEYCODE_0, "0)")
        put(KeyEvent.KEYCODE_MINUS, "-_")
        put(KeyEvent.KEYCODE_EQUALS, "=+")
        put(KeyEvent.KEYCODE_LEFT_BRACKET, "[{")
        put(KeyEvent.KEYCODE_RIGHT_BRACKET, "]}")
        put(KeyEvent.KEYCODE_BACKSLASH, "\\|")
        put(KeyEvent.KEYCODE_SEMICOLON, ";:")
        put(KeyEvent.KEYCODE_APOSTROPHE, "'\"")
        put(KeyEvent.KEYCODE_COMMA, ",<")
        put(KeyEvent.KEYCODE_PERIOD, ".>")
        put(KeyEvent.KEYCODE_SLASH, "/?")
        ('a'..'z').forEachIndexed { i, letter -> put(KeyEvent.KEYCODE_A + i, "$letter${letter.uppercaseChar()}") }
    }

    val US: Keyboard.Layout = layoutOf(US_KEYS)

    /** keyboard_layout_russian.kcm, Android's Russian layout. */
    val RUSSIAN: Keyboard.Layout = layoutOf(
        US_KEYS + mapOf(
            KeyEvent.KEYCODE_GRAVE to "ёЁ", KeyEvent.KEYCODE_2 to "2\"", KeyEvent.KEYCODE_3 to "3№", KeyEvent.KEYCODE_4 to "4;",
            KeyEvent.KEYCODE_6 to "6:", KeyEvent.KEYCODE_7 to "7?",
            KeyEvent.KEYCODE_LEFT_BRACKET to "хХ", KeyEvent.KEYCODE_RIGHT_BRACKET to "ъЪ", KeyEvent.KEYCODE_BACKSLASH to "\\/",
            KeyEvent.KEYCODE_SEMICOLON to "жЖ", KeyEvent.KEYCODE_APOSTROPHE to "эЭ",
            KeyEvent.KEYCODE_COMMA to "бБ", KeyEvent.KEYCODE_PERIOD to "юЮ", KeyEvent.KEYCODE_SLASH to ".,",
        ) + "qwertyuiopasdfghjklzxcvbnm".zip("йцукенгшщзфывапролдячсмить").associate { (latin, cyrillic) ->
            KeyEvent.KEYCODE_A + (latin - 'a') to "$cyrillic${cyrillic.uppercaseChar()}"
        },
    )

    /** A layout with no characters but those given. */
    fun only(vararg keys: Pair<Int, IntArray>): Keyboard.Layout {
        val map = keys.toMap()
        return Keyboard.Layout { keyCode, metaState -> map[keyCode]?.get(if (metaState and KeyEvent.META_SHIFT_ON != 0) 1 else 0) ?: 0 }
    }

    /** What KeyCharacterMap.get gives for a dead key with a combining accent. */
    fun deadKey(accent: Int) = KeyCharacterMap.COMBINING_ACCENT or accent

    private fun layoutOf(keys: Map<Int, String>) = Keyboard.Layout { keyCode, metaState ->
        val characters = keys[keyCode] ?: return@Layout 0
        characters[if (metaState and KeyEvent.META_SHIFT_ON != 0) 1 else 0].code
    }
}
