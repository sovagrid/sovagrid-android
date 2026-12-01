/* SPDX-License-Identifier: MIT
 * Copyright (C) 2026 Jigokuraku01
 */
package org.sovagrid.android

import android.text.Selection
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.InputConnection

/** Android owns IME composition; xterm owns rendering and terminal escape sequences. */
internal class TerminalInput(
    private val view: View,
    private val isActive: () -> Boolean,
    private val onInput: (String) -> Unit,
    private val applicationCursor: () -> Boolean = { false },
) {
    private var accent = 0

    fun connection(): InputConnection = object : BaseInputConnection(view, false) {
        // Fallback mode commits the platform's composing Editable as key events exactly once.
        override fun sendKeyEvent(event: KeyEvent): Boolean = key(event)
        override fun performEditorAction(actionCode: Int): Boolean = emit("\r")
        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean =
            delete(beforeLength, afterLength, false)
        override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean =
            delete(beforeLength, afterLength, true)

        private fun delete(before: Int, after: Int, codePoints: Boolean): Boolean {
            if (!isActive() || before !in 0..4096 || after !in 0..4096) return false
            val text = editable ?: return false
            var start = minOf(Selection.getSelectionStart(text), Selection.getSelectionEnd(text)).coerceAtLeast(0)
            var end = maxOf(Selection.getSelectionStart(text), Selection.getSelectionEnd(text)).coerceAtLeast(0)
            val composingStart = getComposingSpanStart(text)
            val composingEnd = getComposingSpanEnd(text)
            if (composingStart >= 0 && composingEnd >= 0) {
                start = minOf(start, composingStart, composingEnd)
                end = maxOf(end, composingStart, composingEnd)
            }
            val availableBefore = if (codePoints) Character.codePointCount(text, 0, start) else start
            val availableAfter = if (codePoints) Character.codePointCount(text, end, text.length) else text.length - end
            if (codePoints) super.deleteSurroundingTextInCodePoints(before, after)
            else super.deleteSurroundingText(before, after)
            emit("\u007f".repeat((before - availableBefore).coerceAtLeast(0)) +
                "\u001b[3~".repeat((after - availableAfter).coerceAtLeast(0)))
            return true
        }
    }

    /** Consume terminal keys before WebView can also dispatch them to its hidden textarea. */
    @Suppress("DEPRECATION") // BaseInputConnection fallback still commits multi-character text this way.
    fun key(event: KeyEvent): Boolean {
        if (!isActive()) return false
        if (event.action == KeyEvent.ACTION_MULTIPLE && event.characters != null) {
            accent = 0
            return emit(event.characters)
        }
        if (event.keyCode in systemKeys) return false
        if (event.action == KeyEvent.ACTION_UP || KeyEvent.isModifierKey(event.keyCode)) return true
        if (event.action != KeyEvent.ACTION_DOWN) return false
        TerminalKeys.special(event.keyCode, event.isShiftPressed, event.isAltPressed, event.isCtrlPressed, applicationCursor())
            ?.let { accent = 0; return emit(it) }
        val meta = event.metaState and KeyEvent.META_CTRL_MASK.inv() and KeyEvent.META_ALT_MASK.inv()
        val unicode = event.getUnicodeChar(meta)
        if (event.isCtrlPressed) {
            accent = 0
            if (unicode == 0) return true
            val control = TerminalKeys.control(String(Character.toChars(unicode and KeyCharacterMap.COMBINING_ACCENT_MASK))) ?: return true
            return emit(if (event.isAltPressed) "\u001b$control" else control)
        }
        if (unicode == 0) return false
        if (unicode and KeyCharacterMap.COMBINING_ACCENT != 0) {
            accent = unicode and KeyCharacterMap.COMBINING_ACCENT_MASK
            return true
        }
        var text = String(Character.toChars(unicode))
        if (accent != 0) {
            val combined = KeyCharacterMap.getDeadChar(accent, unicode)
            text = if (combined != 0) String(Character.toChars(combined)) else String(Character.toChars(accent)) + text
            accent = 0
        }
        if (event.isAltPressed) text = "\u001b$text"
        return emit(text)
    }

    private fun emit(text: String): Boolean {
        if (!isActive()) return false
        if (text.isNotEmpty()) onInput(text)
        return true
    }

    private companion object {
        val systemKeys = setOf(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_APP_SWITCH,
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE,
            KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_MENU)
    }
}
