/* SPDX-License-Identifier: MIT
 * Copyright (C) 2026 Jigokuraku01
 */
package org.sovagrid.android

import android.content.Context
import android.text.TextUtils
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.roundToInt

/** Connection controls give their space to the ordinary terminal after SSH opens. */
internal class TerminalWorkspace(
    context: Context,
    target: String,
    onBack: () -> Unit,
    onDisconnect: () -> Unit,
    onExtras: () -> Unit,
    onInput: (String) -> Unit,
    onKeyboard: () -> Unit,
) : LinearLayout(context) {
    val status = TextView(context).apply {
        textSize = 15f
        setPadding(16.dp(), 8.dp(), 16.dp(), 8.dp())
    }
    val authForm = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(16.dp(), 8.dp(), 16.dp(), 16.dp())
    }
    private val authControls = ScrollView(context).apply { addView(authForm) }
    private val disconnect = action("Отключиться", onDisconnect)
    private val accessory = LinearLayout(context).apply {
        orientation = HORIZONTAL
        setPadding(4.dp(), 0, 4.dp(), 0)
        for ((title, bytes) in listOf("Tab" to "\t", "Esc" to "\u001b", "Ctrl+C" to "\u0003")) {
            addView(action(title) { onInput(bytes) }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }
        addView(action("Клавиатура", onKeyboard), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1.6f))
    }
    private var surface: TerminalSurface? = null

    init {
        orientation = VERTICAL
        val toolbar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            setPadding(4.dp(), 0, 4.dp(), 0)
            addView(action("‹", onBack).apply {
                textSize = 24f
                contentDescription = "Вернуться к серверам"
            }, LayoutParams(44.dp(), LayoutParams.WRAP_CONTENT))
            addView(TextView(context).apply {
                text = target
                textSize = 15f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.MIDDLE
                setPadding(8.dp(), 0, 8.dp(), 0)
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { gravity = android.view.Gravity.CENTER_VERTICAL })
            addView(disconnect)
            addView(action("⋯", onExtras).apply { contentDescription = "Дополнительно" },
                LayoutParams(44.dp(), LayoutParams.WRAP_CONTENT))
        }
        addView(toolbar)
        addView(status)
        addView(authControls, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(accessory, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        showConnected(false)
    }

    fun mountTerminal(value: TerminalSurface) {
        surface = value
        value.visibility = View.GONE
        addView(value, childCount - 1, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    fun showConnected(connected: Boolean) {
        surface?.setInputEnabled(connected)
        authControls.visibility = if (connected) View.GONE else View.VISIBLE
        status.visibility = if (connected) View.GONE else View.VISIBLE
        surface?.visibility = if (connected) View.VISIBLE else View.GONE
        accessory.visibility = if (connected) View.VISIBLE else View.GONE
        disconnect.visibility = if (connected) View.VISIBLE else View.GONE
    }

    private fun action(title: String, onClick: () -> Unit) = Button(context).apply {
        text = title
        isAllCaps = false
        minimumWidth = 0
        minHeight = 44.dp()
        setOnClickListener { onClick() }
    }

    private fun Int.dp() = (this * resources.displayMetrics.density).roundToInt()
}
