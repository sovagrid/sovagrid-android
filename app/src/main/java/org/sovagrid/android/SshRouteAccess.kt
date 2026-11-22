/* SPDX-License-Identifier: MIT
 * Copyright (C) 2026 Jigokuraku01
 */
package org.sovagrid.android

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import org.sovagrid.ssh.Authentication
import org.sovagrid.ssh.AuthenticationFailedException
import org.sovagrid.ssh.Endpoint
import org.sovagrid.ssh.HostKeyChangedException
import org.sovagrid.ssh.JumpHost
import org.sovagrid.ssh.SshClientCore
import java.util.concurrent.Executor

internal class OrderedSshLogin(
    val endpoint: Endpoint,
    val pin: String,
    val credential: SessionSshCredential
) {
    fun authenticate(context: Context): Authentication = when (credential) {
        is SessionSshCredential.Password -> Authentication.Password(credential.chars)
        is SessionSshCredential.Key -> Authentication.PrivateKey(SshKeyPicker.read(context, credential.uri), credential.passphrase)
    }

    fun jump(context: Context) = JumpHost(endpoint, pin, authenticate(context))
    fun clear() = credential.clear()
}

internal class OrderedSshRequest(val destination: OrderedSshLogin, val hops: List<OrderedSshLogin>) {
    fun clear() {
        destination.clear()
        hops.forEach { it.clear() }
    }
}

/** SSH route entry used by the terminal, SFTP and the Hub WebView. All pins belong to the saved route. */
internal class SshRouteAccess(
    private val activity: Activity,
    private val store: HostStore,
    private val server: SavedServer,
    private val ssh: SshClientCore,
    private val worker: Executor,
    private val status: TextView,
    action: String,
    private val connect: (OrderedSshRequest) -> Unit
) {
    private val view = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val pendingAction = Button(activity).apply {
        text = action
        isAllCaps = false
        setOnClickListener { advance() }
    }
    private val peers = server.route.map { it.endpoint } + server.endpoint
    private val fields = peers.indices.map(::CredentialsFields)
    private var selectedField: Int? = null
    private var review: AlertDialog? = null
    private var epoch = 0
    private var busy = false

    init {
        fields.forEach { view.addView(it.box) }
        view.addView(pendingAction)
        refresh()
    }

    fun attach(parent: LinearLayout) = parent.addView(view)
    fun visible(visible: Boolean) { view.visibility = if (visible) View.VISIBLE else View.GONE }

    fun clear() {
        epoch++
        review?.dismiss()
        review = null
        fields.forEach { it.password.text?.clear(); it.passphrase.text?.clear() }
        setBusy(false)
    }

    fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        if (requestCode != KEY_REQUEST) return false
        val field = selectedField?.let(fields::get)
        selectedField = null
        if (field != null && resultCode == Activity.RESULT_OK) {
            val uri = data?.data ?: return true
            if (uri.scheme == "content" || SshKeyPicker.internal(uri)) {
                if (!store.recordRouteKey(server.id, SshKeyReference.id(uri.toString()), slot(field.index))) {
                    status.text = "Не удалось сохранить выбор ключа."
                    return true
                }
                field.keyUri = uri
                field.passphrase.text?.clear()
                field.refresh()
            }
        }
        return true
    }

    private fun slot(index: Int): Int? = index.takeIf { it < peers.lastIndex }

    private fun currentPins(): List<String?>? {
        val profile = store.all().firstOrNull { it.id == server.id } ?: return null
        if (profile.route.map { it.endpoint } + profile.endpoint != peers) return null
        return profile.route.map { it.pinnedKey } + profile.pinnedKey
    }

    private fun refresh() {
        val pins = currentPins()
        fields.forEach { it.reset.visibility = if (pins?.get(it.index) != null) View.VISIBLE else View.GONE }
        pendingAction.isEnabled = !busy && pins != null
    }

    fun setBusy(value: Boolean) {
        busy = value
        refresh()
    }

    private fun advance() {
        if (busy) return
        val pins = currentPins() ?: return
        val next = pins.indexOfFirst { it == null }
        val count = if (next < 0) peers.size else next
        val logins = mutableListOf<OrderedSshLogin>()
        for (i in 0 until count) {
            val credential = fields[i].credential()
            if (credential == null) {
                logins.forEach { it.clear() }
                status.text = "Введите данные входа для ${peers[i].routeAddress()}."
                return
            }
            logins.add(OrderedSshLogin(peers[i], checkNotNull(pins[i]), credential))
        }
        if (next == -1) {
            setBusy(true)
            connect(OrderedSshRequest(logins.last(), logins.dropLast(1)))
            return
        }

        setBusy(true)
        val token = ++epoch
        val peer = peers[next]
        status.text = "Получаем отпечаток ${peer.routeAddress()}…"
        worker.execute {
            try {
                val key = ssh.probe(peer, logins.map { it.jump(activity) })
                activity.runOnUiThread {
                    if (token != epoch || activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    review = AlertDialog.Builder(activity)
                        .setTitle("Проверьте ключ ${peer.host}")
                        .setMessage("${peer.routeAddress()}\n${key.algorithm}\n${key.fingerprintSha256}\n\nСравните отпечаток с сервером через независимый канал.")
                        .setPositiveButton("Совпадает, доверять") { _, _ ->
                            if (token != epoch) return@setPositiveButton
                            if (currentPins() != null && store.approveRoutePin(server.id, key.wireBase64, slot(next))) {
                                status.text = "Ключ ${peer.routeAddress()} подтверждён."
                                setBusy(false)
                                advance()
                            } else {
                                status.text = "Профиль изменился. Проверьте маршрут и повторите."
                                setBusy(false)
                            }
                        }
                        .setNegativeButton("Отмена") { _, _ -> setBusy(false) }
                        .setOnCancelListener { setBusy(false) }
                        .show()
                }
            } catch (error: Exception) {
                activity.runOnUiThread {
                    if (token != epoch || activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    status.text = when (error) {
                        is HostKeyChangedException -> "Ключ ${error.endpoint?.routeAddress() ?: "узла"} изменился. Подключение заблокировано."
                        is AuthenticationFailedException -> "Проверьте данные входа для ${error.endpoint?.routeAddress() ?: "узла"}."
                        else -> "Не удалось открыть SSH-маршрут до ${peer.routeAddress()}."
                    }
                    setBusy(false)
                }
            } finally { logins.forEach { it.clear() } }
        }
    }

    private inner class CredentialsFields(val index: Int) {
        val endpoint = peers[index]
        var keyUri: Uri? = store.routeKey(server.id, slot(index))?.let { Uri.parse(SshKeyReference.uri(it)) }
        val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val password = secret("SSH-пароль")
        val passphrase = secret("Пароль ключа, если есть")
        val keyMode = CheckBox(activity).apply {
            text = "Войти с SSH-ключом"
            isChecked = keyUri != null
        }
        val key = Button(activity).apply {
            isAllCaps = false
            setOnClickListener { SshKeyPicker.choose(activity, KEY_REQUEST) { selectedField = index } }
        }
        val reset = Button(activity).apply {
            text = "Сбросить сохранённый отпечаток"
            isAllCaps = false
            setOnClickListener {
                if (busy) return@setOnClickListener
                AlertDialog.Builder(activity)
                    .setTitle("Сбросить отпечаток ${endpoint.host}?")
                    .setMessage("При следующем входе проверьте новый отпечаток через независимый канал.")
                    .setPositiveButton("Сбросить") { _, _ ->
                        if (!store.setRoutePin(server.id, null, slot(index))) status.text = "Не удалось сохранить изменение."
                        this@SshRouteAccess.refresh()
                    }
                    .setNegativeButton("Отмена", null)
                    .show()
            }
        }

        init {
            val role = if (index == peers.lastIndex) "Конечный сервер" else "Переход ${index + 1}"
            box.addView(TextView(activity).apply { text = "$role · ${endpoint.routeAddress()}"; textSize = 17f })
            for (element in listOf(keyMode, password, key, passphrase, reset)) box.addView(element)
            keyMode.setOnCheckedChangeListener { _, _ ->
                password.text?.clear()
                passphrase.text?.clear()
                refresh()
            }
            refresh()
        }

        fun refresh() {
            val usesKey = keyMode.isChecked
            password.visibility = if (usesKey) View.GONE else View.VISIBLE
            key.visibility = if (usesKey) View.VISIBLE else View.GONE
            passphrase.visibility = if (usesKey && !SshKeyPicker.internal(keyUri)) View.VISIBLE else View.GONE
            key.text = SshKeyPicker.description(activity, keyUri)
        }

        fun credential(): SessionSshCredential? = if (keyMode.isChecked) {
            keyUri?.let { SessionSshCredential.Key(it, copySecret(passphrase)) }
        } else if (password.text.isNotEmpty()) {
            SessionSshCredential.Password(copySecret(password))
        } else null
    }

    private fun secret(hint: String) = EditText(activity).apply {
        this.hint = hint
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        isSaveEnabled = false
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
    }

    private fun copySecret(field: EditText): CharArray =
        CharArray(field.length()).also { field.text.getChars(0, it.size, it, 0) }

    companion object { private const val KEY_REQUEST = 1698 }
}

internal fun Endpoint.routeAddress() = "$username@$host:$port"
