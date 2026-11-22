/* SPDX-License-Identifier: MIT
 * Copyright (C) 2026 Jigokuraku01
 */
package org.sovagrid.android

import android.content.Context
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import org.sovagrid.ssh.Endpoint
import org.sovagrid.ssh.MAX_SSH_HOPS

internal class SshRouteEditor(context: Context, reverseDestination: () -> Unit) : LinearLayout(context) {
    private data class Row(
        val box: LinearLayout,
        val title: TextView,
        val host: EditText,
        val port: EditText,
        val username: EditText,
        val up: Button,
        val down: Button,
        val remove: Button
    )

    private val rows = mutableListOf<Row>()
    private val list = LinearLayout(context).apply { orientation = VERTICAL }
    private val addButton = Button(context).apply {
        text = "Добавить переход"
        isAllCaps = false
        setOnClickListener { addHop() }
    }

    init {
        orientation = VERTICAL
        addView(TextView(context).apply {
            text = "Первый узел доступен с телефона. Каждый следующий адрес открывается из сети предыдущего узла."
        })
        addView(list)
        addView(addButton)
        addView(Button(context).apply {
            text = "Цель за обратным туннелем"
            isAllCaps = false
            setOnClickListener { reverseDestination() }
        })
        addHop()
    }

    fun endpoints(): List<Endpoint>? {
        if (rows.isEmpty()) return emptyList()
        val hops = mutableListOf<Endpoint>()
        for (row in rows) {
            val endpoint = runCatching {
                Endpoint(row.host.text.toString().trim(), row.port.text.toString().toInt(),
                    row.username.text.toString().trim())
            }.getOrNull()
            if (endpoint == null) {
                row.host.error = "Проверьте адрес, порт и пользователя этого перехода"
                row.host.requestFocus()
                return null
            }
            hops.add(endpoint)
        }
        return hops
    }

    private fun addHop() {
        val box = LinearLayout(context).apply { orientation = VERTICAL }
        val title = TextView(context).apply { textSize = 17f }
        val host = field("Адрес перехода")
        val port = field("Порт перехода").apply { inputType = InputType.TYPE_CLASS_NUMBER; setText("22") }
        val username = field("Пользователь перехода")
        val up = Button(context).apply { text = "Выше"; isAllCaps = false }
        val down = Button(context).apply { text = "Ниже"; isAllCaps = false }
        val remove = Button(context).apply { text = "Удалить"; isAllCaps = false }
        val actions = LinearLayout(context).apply {
            for (action in listOf(up, down, remove)) addView(action, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }
        for (view in listOf(title, host, port, username, actions)) box.addView(view)
        val row = Row(box, title, host, port, username, up, down, remove)
        up.setOnClickListener { move(row, -1) }
        down.setOnClickListener { move(row, 1) }
        remove.setOnClickListener { if (rows.size > 1) { rows.remove(row); renderOrder() } }
        rows.add(row)
        renderOrder()
    }

    private fun field(hint: String) = EditText(context).apply { this.hint = hint; isSingleLine = true }

    private fun move(row: Row, offset: Int) {
        val current = rows.indexOf(row)
        val next = current + offset
        if (next !in rows.indices) return
        rows.removeAt(current)
        rows.add(next, row)
        renderOrder()
    }

    private fun renderOrder() {
        list.removeAllViews()
        rows.forEachIndexed { index, row ->
            row.title.text = if (index == 0) "Первый узел" else "Переход ${index + 1}"
            row.up.isEnabled = index > 0
            row.down.isEnabled = index < rows.lastIndex
            row.remove.isEnabled = rows.size > 1
            list.addView(row.box)
        }
        addButton.isEnabled = rows.size < MAX_SSH_HOPS
    }
}
