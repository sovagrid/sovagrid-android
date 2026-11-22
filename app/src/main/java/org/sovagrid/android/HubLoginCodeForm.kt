/* SPDX-License-Identifier: MIT
 * Copyright (C) 2026 Jigokuraku01
 */
package org.sovagrid.android

import android.content.Context
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.roundToInt

internal class HubLoginCodeForm(context: Context, account: String, onCancel: () -> Unit) {
    private var method = HubCodeMethod.TOTP
    private val instructions = label(context, "")
    private val code = EditText(context).apply {
        isSingleLine = true
        isSaveEnabled = false
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
    }
    private val switch = Button(context).apply {
        setOnClickListener {
            if (confirm.isEnabled) setMethod(if (method == HubCodeMethod.TOTP) HubCodeMethod.RECOVERY else HubCodeMethod.TOTP)
        }
    }
    val status = label(context, "", 14f).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
    val confirm = Button(context).apply { text = "Подтвердить вход" }
    val root = ScrollView(context).apply {
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (16 * resources.displayMetrics.density).roundToInt()
            setPadding(padding, padding, padding, padding)
            addView(label(context, "Подтвердите вход", 26f))
            addView(label(context, account, 14f))
            addView(instructions)
            addView(code)
            addView(confirm)
            addView(status)
            addView(switch)
            addView(Button(context).apply {
                text = "Вернуться ко входу"
                setOnClickListener {
                    code.text.clear()
                    onCancel()
                }
            })
        })
    }

    init {
        setMethod(HubCodeMethod.TOTP)
    }

    fun onSubmit(submit: (HubCodeMethod, CharArray) -> Unit) {
        confirm.setOnClickListener {
            if (!method.accepts(code.text)) {
                code.error = if (method == HubCodeMethod.TOTP) "Введите 6 цифр." else "Проверьте формат резервного кода."
                return@setOnClickListener
            }
            val secret = CharArray(code.length()) { code.text[it] }
            code.text.clear()
            submit(method, secret)
        }
    }

    private fun setMethod(next: HubCodeMethod) {
        method = next
        val recovery = method == HubCodeMethod.RECOVERY
        instructions.text = if (recovery) "Введите один из сохранённых резервных кодов."
            else "Введите 6 цифр из приложения-аутентификатора."
        code.text.clear()
        code.error = null
        status.text = ""
        code.hint = if (recovery) "Резервный код" else "Код из приложения"
        code.inputType = if (recovery) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            else InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        code.filters = arrayOf(InputFilter.LengthFilter(if (recovery) 35 else 6))
        switch.text = if (recovery) "Использовать приложение" else "Использовать резервный код"
    }

    private fun label(context: Context, value: String, size: Float = 16f) = TextView(context).apply {
        text = value
        textSize = size
        val padding = (6 * resources.displayMetrics.density).roundToInt()
        setPadding(0, padding, 0, padding)
    }
}
