/* SPDX-License-Identifier: MIT
 * Copyright (C) 2026 Jigokuraku01
 */
package org.sovagrid.android

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TerminalKeysTest {
    @Test fun mapsCommonControlKeys() {
        assertEquals("\u0003", TerminalKeys.control("c"))
        assertEquals("\u0004", TerminalKeys.control("D"))
        assertEquals("\u001b", TerminalKeys.control("["))
        assertEquals("\u007f", TerminalKeys.control("?"))
    }

    @Test fun doesNotTransformPasteOrArrowSequence() {
        assertNull(TerminalKeys.control("paste"))
        assertNull(TerminalKeys.control("\u001b[A"))
        assertNull(TerminalKeys.control("ж"))
    }

    @Test fun mapsEditingKeys() {
        val sequences = mapOf(
            KeyEvent.KEYCODE_ENTER to "\r",
            KeyEvent.KEYCODE_NUMPAD_ENTER to "\r",
            KeyEvent.KEYCODE_TAB to "\t",
            KeyEvent.KEYCODE_ESCAPE to "\u001b",
            KeyEvent.KEYCODE_DEL to "\u007f",
            KeyEvent.KEYCODE_FORWARD_DEL to "\u001b[3~",
            KeyEvent.KEYCODE_INSERT to "\u001b[2~",
        )
        sequences.forEach { (keyCode, expected) ->
            assertEquals("keyCode=$keyCode", expected, TerminalKeys.special(keyCode))
        }
    }

    @Test fun mapsCursorAndPagingKeys() {
        val sequences = mapOf(
            KeyEvent.KEYCODE_DPAD_UP to "\u001b[A",
            KeyEvent.KEYCODE_DPAD_DOWN to "\u001b[B",
            KeyEvent.KEYCODE_DPAD_RIGHT to "\u001b[C",
            KeyEvent.KEYCODE_DPAD_LEFT to "\u001b[D",
            KeyEvent.KEYCODE_MOVE_HOME to "\u001b[H",
            KeyEvent.KEYCODE_MOVE_END to "\u001b[F",
            KeyEvent.KEYCODE_PAGE_UP to "\u001b[5~",
            KeyEvent.KEYCODE_PAGE_DOWN to "\u001b[6~",
        )
        sequences.forEach { (keyCode, expected) ->
            assertEquals("keyCode=$keyCode", expected, TerminalKeys.special(keyCode))
        }
    }

    @Test fun mapsFunctionKeys() {
        val sequences = mapOf(
            KeyEvent.KEYCODE_F1 to "\u001bOP",
            KeyEvent.KEYCODE_F2 to "\u001bOQ",
            KeyEvent.KEYCODE_F3 to "\u001bOR",
            KeyEvent.KEYCODE_F4 to "\u001bOS",
            KeyEvent.KEYCODE_F5 to "\u001b[15~",
            KeyEvent.KEYCODE_F6 to "\u001b[17~",
            KeyEvent.KEYCODE_F7 to "\u001b[18~",
            KeyEvent.KEYCODE_F8 to "\u001b[19~",
            KeyEvent.KEYCODE_F9 to "\u001b[20~",
            KeyEvent.KEYCODE_F10 to "\u001b[21~",
            KeyEvent.KEYCODE_F11 to "\u001b[23~",
            KeyEvent.KEYCODE_F12 to "\u001b[24~",
        )
        sequences.forEach { (keyCode, expected) ->
            assertEquals("keyCode=$keyCode", expected, TerminalKeys.special(keyCode))
        }
    }

    @Test fun switchesUnmodifiedCursorKeysWithApplicationCursorMode() {
        val sequences = mapOf(
            KeyEvent.KEYCODE_DPAD_UP to ("\u001b[A" to "\u001bOA"),
            KeyEvent.KEYCODE_DPAD_DOWN to ("\u001b[B" to "\u001bOB"),
            KeyEvent.KEYCODE_DPAD_RIGHT to ("\u001b[C" to "\u001bOC"),
            KeyEvent.KEYCODE_DPAD_LEFT to ("\u001b[D" to "\u001bOD"),
            KeyEvent.KEYCODE_MOVE_HOME to ("\u001b[H" to "\u001bOH"),
            KeyEvent.KEYCODE_MOVE_END to ("\u001b[F" to "\u001bOF"),
        )
        sequences.forEach { (keyCode, expected) ->
            assertEquals(
                "mode on, keyCode=$keyCode", expected.second,
                TerminalKeys.special(keyCode, applicationCursor = true),
            )
            assertEquals(
                "mode off, keyCode=$keyCode", expected.first,
                TerminalKeys.special(keyCode, applicationCursor = false),
            )
        }
    }

    @Test fun keepsModifiedCursorSequencesInApplicationCursorMode() {
        val sequences = mapOf(
            KeyEvent.KEYCODE_DPAD_UP to "\u001b[1;5A",
            KeyEvent.KEYCODE_DPAD_DOWN to "\u001b[1;5B",
            KeyEvent.KEYCODE_DPAD_RIGHT to "\u001b[1;5C",
            KeyEvent.KEYCODE_DPAD_LEFT to "\u001b[1;5D",
            KeyEvent.KEYCODE_MOVE_HOME to "\u001b[1;5H",
            KeyEvent.KEYCODE_MOVE_END to "\u001b[1;5F",
        )
        sequences.forEach { (keyCode, expected) ->
            assertEquals(
                "keyCode=$keyCode", expected,
                TerminalKeys.special(keyCode, control = true, applicationCursor = true),
            )
        }
        assertEquals(
            "\u001b[1;2A",
            TerminalKeys.special(KeyEvent.KEYCODE_DPAD_UP, shift = true, applicationCursor = true),
        )
        assertEquals(
            "\u001b[1;3H",
            TerminalKeys.special(KeyEvent.KEYCODE_MOVE_HOME, alt = true, applicationCursor = true),
        )
        assertEquals(
            "\u001b[1;8F",
            TerminalKeys.special(
                KeyEvent.KEYCODE_MOVE_END, shift = true, alt = true, control = true, applicationCursor = true,
            ),
        )
    }

    @Test fun combinesShiftAltAndControlModifiers() {
        val keyCode = KeyEvent.KEYCODE_DPAD_LEFT
        assertEquals("\u001b[1;2D", TerminalKeys.special(keyCode, shift = true))
        assertEquals("\u001b[1;3D", TerminalKeys.special(keyCode, alt = true))
        assertEquals("\u001b[1;4D", TerminalKeys.special(keyCode, shift = true, alt = true))
        assertEquals("\u001b[1;5D", TerminalKeys.special(keyCode, control = true))
        assertEquals("\u001b[1;6D", TerminalKeys.special(keyCode, shift = true, control = true))
        assertEquals("\u001b[1;7D", TerminalKeys.special(keyCode, alt = true, control = true))
        assertEquals("\u001b[1;8D", TerminalKeys.special(keyCode, shift = true, alt = true, control = true))
    }

    @Test fun appliesModifiersToCursorAndFunctionKeyFamilies() {
        val sequences = mapOf(
            KeyEvent.KEYCODE_DPAD_UP to "\u001b[1;5A",
            KeyEvent.KEYCODE_DPAD_DOWN to "\u001b[1;5B",
            KeyEvent.KEYCODE_DPAD_RIGHT to "\u001b[1;5C",
            KeyEvent.KEYCODE_MOVE_HOME to "\u001b[1;5H",
            KeyEvent.KEYCODE_MOVE_END to "\u001b[1;5F",
            KeyEvent.KEYCODE_F1 to "\u001b[1;5P",
            KeyEvent.KEYCODE_F2 to "\u001b[1;5Q",
            KeyEvent.KEYCODE_F3 to "\u001b[1;5R",
            KeyEvent.KEYCODE_F4 to "\u001b[1;5S",
            KeyEvent.KEYCODE_F5 to "\u001b[15;5~",
            KeyEvent.KEYCODE_F6 to "\u001b[17;5~",
            KeyEvent.KEYCODE_F7 to "\u001b[18;5~",
            KeyEvent.KEYCODE_F8 to "\u001b[19;5~",
            KeyEvent.KEYCODE_F9 to "\u001b[20;5~",
            KeyEvent.KEYCODE_F10 to "\u001b[21;5~",
            KeyEvent.KEYCODE_F11 to "\u001b[23;5~",
            KeyEvent.KEYCODE_F12 to "\u001b[24;5~",
        )
        sequences.forEach { (keyCode, expected) ->
            assertEquals("keyCode=$keyCode", expected, TerminalKeys.special(keyCode, control = true))
        }
    }

    @Test fun appliesModifiersToTildeNavigationKeys() {
        assertEquals("\u001b[3;3~", TerminalKeys.special(KeyEvent.KEYCODE_FORWARD_DEL, alt = true))
        assertEquals("\u001b[2;2~", TerminalKeys.special(KeyEvent.KEYCODE_INSERT, shift = true))
        assertEquals("\u001b[5;5~", TerminalKeys.special(KeyEvent.KEYCODE_PAGE_UP, control = true))
        assertEquals("\u001b[6;6~", TerminalKeys.special(KeyEvent.KEYCODE_PAGE_DOWN, shift = true, control = true))
    }

    @Test fun mapsShiftTabToBackTab() {
        assertEquals("\u001b[Z", TerminalKeys.special(KeyEvent.KEYCODE_TAB, shift = true))
        assertEquals("\u001b[Z", TerminalKeys.special(KeyEvent.KEYCODE_TAB, shift = true, control = true))
        assertEquals("\u001b\u001b[Z", TerminalKeys.special(KeyEvent.KEYCODE_TAB, shift = true, alt = true))
    }

    @Test fun prefixesPlainSpecialKeysWithEscapeForAlt() {
        assertEquals("\u001b\r", TerminalKeys.special(KeyEvent.KEYCODE_ENTER, alt = true))
        assertEquals("\u001b\r", TerminalKeys.special(KeyEvent.KEYCODE_NUMPAD_ENTER, alt = true))
        assertEquals("\u001b\t", TerminalKeys.special(KeyEvent.KEYCODE_TAB, alt = true))
        assertEquals("\u001b\u001b", TerminalKeys.special(KeyEvent.KEYCODE_ESCAPE, alt = true))
        assertEquals("\u001b\u007f", TerminalKeys.special(KeyEvent.KEYCODE_DEL, alt = true))
    }

    @Test fun leavesPrintableAndAndroidNavigationKeysToTheirOwners() {
        assertNull(TerminalKeys.special(KeyEvent.KEYCODE_A))
        assertNull(TerminalKeys.special(KeyEvent.KEYCODE_A, control = true))
        assertNull(TerminalKeys.special(KeyEvent.KEYCODE_SPACE))
        assertNull(TerminalKeys.special(KeyEvent.KEYCODE_HOME))
        assertNull(TerminalKeys.special(KeyEvent.KEYCODE_BACK))
        assertNull(TerminalKeys.special(KeyEvent.KEYCODE_SHIFT_LEFT))
        assertNull(TerminalKeys.special(KeyEvent.KEYCODE_UNKNOWN))
    }
}
