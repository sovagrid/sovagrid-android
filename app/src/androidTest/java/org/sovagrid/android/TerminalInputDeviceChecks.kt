/* SPDX-License-Identifier: MIT
 * Copyright (C) 2026 Jigokuraku01
 */
package org.sovagrid.android

import android.app.Instrumentation
import android.os.SystemClock
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View

/** Exercises real platform composition; local JVM Android stubs cannot implement InputConnection. */
internal fun Instrumentation.checkTerminalInput() {
    var failure: Throwable? = null
    runOnMainSync {
      try {
        val output = StringBuilder()
        var active = true
        val input = TerminalInput(View(targetContext), { active }, { output.append(it) })
        val ime = input.connection()
        fun expect(text: String) {
            check(output.toString() == text) { "Unexpected terminal input bytes" }
            output.clear()
        }
        ime.commitText("U", 1)
        ime.commitText("I_OK", 1)
        expect("UI_OK")
        ime.setComposingText("n", 1)
        ime.setComposingText("ni", 1)
        expect("")
        ime.commitText("你好🙂", 1)
        ime.finishComposingText()
        expect("你好🙂")
        ime.setComposingText("café", 1)
        ime.finishComposingText()
        ime.finishComposingText()
        expect("café")
        ime.setComposingText("ab", 1)
        ime.setComposingText("a", 1)
        expect("")
        ime.finishComposingText()
        expect("a")
        ime.deleteSurroundingText(2, 1)
        expect("\u007f\u007f\u001b[3~")
        ime.setComposingText("🙂", 1)
        ime.setComposingText("", 1)
        ime.finishComposingText()
        expect("")
        ime.deleteSurroundingTextInCodePoints(1, 0)
        expect("\u007f")
        ime.performEditorAction(0)
        expect("\r")
        val now = SystemClock.uptimeMillis()
        val shift = KeyEvent.META_SHIFT_ON
        input.key(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_U, 0, shift))
        input.key(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_U, 0, shift))
        input.key(KeyEvent(now, "🙂", KeyCharacterMap.VIRTUAL_KEYBOARD, 0))
        expect("U🙂")
        input.key(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_C, 0, KeyEvent.META_CTRL_ON))
        expect("\u0003")
        val dead = object : KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_I) {
            override fun getUnicodeChar(metaState: Int): Int = KeyCharacterMap.COMBINING_ACCENT or '^'.code
        }
        val controlDead = object : KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_I, 0, KeyEvent.META_CTRL_ON) {
            override fun getUnicodeChar(metaState: Int): Int = KeyCharacterMap.COMBINING_ACCENT or '^'.code
        }
        input.key(controlDead)
        expect("\u001e")
        input.key(dead)
        input.key(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_C, 0, KeyEvent.META_CTRL_ON))
        expect("\u0003")
        input.key(dead)
        input.key(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE))
        input.key(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_C))
        expect("\u001bc")
        input.key(dead)
        input.key(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
        input.key(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_C))
        expect("\u007fc")
        check(!input.key(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)))
        ime.setComposingText("old session", 1)
        active = false
        ime.commitText("dropped", 1)
        ime.finishComposingText()
        input.key(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_U))
        expect("")
      } catch (error: Throwable) { failure = error }
    }
    failure?.let { throw it }
}
