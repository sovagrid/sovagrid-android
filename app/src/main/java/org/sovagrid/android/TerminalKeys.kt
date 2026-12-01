/* SPDX-License-Identifier: MIT
 * Copyright (C) 2026 Jigokuraku01
 */
package org.sovagrid.android

import android.view.KeyEvent

/** VT sequences for hardware keys and the mobile keyboard's one-shot Ctrl button. */
internal object TerminalKeys {
    fun control(value: String): String? {
        if (value.length != 1) return null
        val char = value[0]
        val code = when (char) {
            in 'a'..'z' -> char.code - 'a'.code + 1
            in 'A'..'Z' -> char.code - 'A'.code + 1
            '@', ' ', '2' -> 0
            '[', '3' -> 27
            '\\', '4' -> 28
            ']', '5' -> 29
            '^', '6' -> 30
            '_', '7' -> 31
            '?', '8' -> 127
            else -> return null
        }
        return code.toChar().toString()
    }

    fun special(
        keyCode: Int,
        shift: Boolean = false,
        alt: Boolean = false,
        control: Boolean = false,
        applicationCursor: Boolean = false,
    ): String? {
        val modifier = 1 + (if (shift) 1 else 0) + (if (alt) 2 else 0) + (if (control) 4 else 0)
        return when (keyCode) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> withAlt("\r", alt)
            KeyEvent.KEYCODE_TAB -> withAlt(if (shift) "\u001b[Z" else "\t", alt)
            KeyEvent.KEYCODE_ESCAPE -> withAlt("\u001b", alt)
            KeyEvent.KEYCODE_DEL -> withAlt("\u007f", alt)
            KeyEvent.KEYCODE_FORWARD_DEL -> tilde(3, modifier)
            KeyEvent.KEYCODE_DPAD_UP -> cursor('A', modifier, applicationCursor)
            KeyEvent.KEYCODE_DPAD_DOWN -> cursor('B', modifier, applicationCursor)
            KeyEvent.KEYCODE_DPAD_RIGHT -> cursor('C', modifier, applicationCursor)
            KeyEvent.KEYCODE_DPAD_LEFT -> cursor('D', modifier, applicationCursor)
            KeyEvent.KEYCODE_MOVE_HOME -> cursor('H', modifier, applicationCursor)
            KeyEvent.KEYCODE_MOVE_END -> cursor('F', modifier, applicationCursor)
            KeyEvent.KEYCODE_PAGE_UP -> tilde(5, modifier)
            KeyEvent.KEYCODE_PAGE_DOWN -> tilde(6, modifier)
            KeyEvent.KEYCODE_INSERT -> tilde(2, modifier)
            KeyEvent.KEYCODE_F1 -> function('P', modifier)
            KeyEvent.KEYCODE_F2 -> function('Q', modifier)
            KeyEvent.KEYCODE_F3 -> function('R', modifier)
            KeyEvent.KEYCODE_F4 -> function('S', modifier)
            KeyEvent.KEYCODE_F5 -> tilde(15, modifier)
            KeyEvent.KEYCODE_F6 -> tilde(17, modifier)
            KeyEvent.KEYCODE_F7 -> tilde(18, modifier)
            KeyEvent.KEYCODE_F8 -> tilde(19, modifier)
            KeyEvent.KEYCODE_F9 -> tilde(20, modifier)
            KeyEvent.KEYCODE_F10 -> tilde(21, modifier)
            KeyEvent.KEYCODE_F11 -> tilde(23, modifier)
            KeyEvent.KEYCODE_F12 -> tilde(24, modifier)
            else -> null
        }
    }

    private fun cursor(final: Char, modifier: Int, applicationCursor: Boolean = false): String =
        when {
            modifier != 1 -> "\u001b[1;$modifier$final"
            applicationCursor -> "\u001bO$final"
            else -> "\u001b[$final"
        }

    private fun function(final: Char, modifier: Int): String =
        if (modifier == 1) "\u001bO$final" else cursor(final, modifier)

    private fun tilde(code: Int, modifier: Int): String =
        if (modifier == 1) "\u001b[$code~" else "\u001b[$code;$modifier~"

    private fun withAlt(sequence: String, alt: Boolean): String =
        if (alt) "\u001b$sequence" else sequence
}
