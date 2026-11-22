/* SPDX-License-Identifier: MIT
 * Copyright (C) 2026 Jigokuraku01
 */
package org.sovagrid.android

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.sovagrid.ssh.Endpoint
import org.sovagrid.ssh.MAX_SSH_HOPS
import java.util.UUID

data class SavedHop(val endpoint: Endpoint, val pinnedKey: String? = null)

data class SavedServer(
    val id: String,
    val label: String,
    val endpoint: Endpoint,
    val pinnedKey: String?,
    val jumpEndpoint: Endpoint? = null,
    val jumpPinnedKey: String? = null,
    val additionalHops: List<SavedHop> = emptyList()
) {
    val route: List<SavedHop> get() = listOfNotNull(jumpEndpoint?.let { SavedHop(it, jumpPinnedKey) }) + additionalHops
    val hasOrderedRoute: Boolean get() = additionalHops.isNotEmpty()
}

/** Only server addresses and public host keys are persisted. No credentials are accepted here. */
class HostStore(context: Context) {
    private val preferences = context.getSharedPreferences("sovagrid_hosts", Context.MODE_PRIVATE)
    private val key = "servers_v1"
    // A downlevel app cannot mistake a partially understood chain for a direct or single-hop profile.
    private val orderedKey = "servers_ordered_routes_v1"

    fun all(): List<SavedServer> =
        load(key).filterNot { it.hasOrderedRoute } + load(orderedKey).filter { it.hasOrderedRoute && it.jumpEndpoint != null }

    private fun load(preference: String): List<SavedServer> {
        val data = preferences.getString(preference, "[]") ?: "[]"
        val array = JSONArray(data)
        return (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            val jump = item.optJSONObject("jump")
            val extra = item.optJSONArray("hops")
            require(extra == null || extra.length() < MAX_SSH_HOPS) { "Invalid SSH profile route" }
            SavedServer(
                id = item.getString("id"),
                label = item.getString("label"),
                endpoint = Endpoint(
                    item.getString("host"),
                    item.getInt("port"),
                    item.getString("username")
                ),
                pinnedKey = item.optString("pinnedKey").takeIf { it.isNotEmpty() },
                jumpEndpoint = jump?.let {
                    Endpoint(it.getString("host"), it.getInt("port"), it.getString("username"))
                },
                jumpPinnedKey = jump?.readPin(),
                additionalHops = if (extra == null) emptyList() else (0 until extra.length()).map { hopIndex ->
                    val hop = extra.getJSONObject(hopIndex)
                    SavedHop(Endpoint(hop.getString("host"), hop.getInt("port"), hop.getString("username")), hop.readPin())
                }
            )
        }
    }

    fun add(label: String, endpoint: Endpoint, jumpEndpoint: Endpoint? = null): SavedServer =
        addRoute(label, endpoint, listOfNotNull(jumpEndpoint))

    fun addRoute(label: String, endpoint: Endpoint, hops: List<Endpoint>): SavedServer = synchronized(lock) {
        require(hops.size <= MAX_SSH_HOPS)
        val jumpEndpoint = hops.firstOrNull()
        val server = SavedServer(UUID.randomUUID().toString(), label.trim(), endpoint, null, jumpEndpoint)
            .copy(additionalHops = hops.drop(1).map { SavedHop(it) })
        check(save(all() + server)) { "Не удалось сохранить профиль SSH" }
        server
    }

    fun remove(id: String) = synchronized(lock) { save(all().filterNot { it.id == id }) }

    /** Public key IDs only: remember which profile/route explicitly selected a device key. */
    fun recordKeySelection(serverId: String, keyId: String?, gateway: Boolean = false): Boolean =
        recordRouteKey(serverId, keyId, if (gateway) 0 else null)

    internal fun routeKey(serverId: String, hop: Int?): String? =
        JSONObject(preferences.getString("ssh_key_selections_v1", "{}") ?: "{}")
            .optString(keySlot(serverId, hop)).takeIf(SshKeyReference::validId)

    internal fun recordRouteKey(serverId: String, keyId: String?, hop: Int?): Boolean = synchronized(lock) {
        val server = all().firstOrNull { it.id == serverId } ?: return false
        if (hop != null && hop !in server.route.indices || keyId != null && !SshKeyReference.validId(keyId)) return false
        val selections = JSONObject(preferences.getString("ssh_key_selections_v1", "{}") ?: "{}")
        val slot = keySlot(serverId, hop)
        if (keyId == null) selections.remove(slot) else selections.put(slot, keyId)
        return preferences.edit().putString("ssh_key_selections_v1", selections.toString()).commit()
    }

    fun keyUsages(keyId: String): List<String> {
        val selections = JSONObject(preferences.getString("ssh_key_selections_v1", "{}") ?: "{}")
        return all().flatMap { server -> listOfNotNull(
            "${server.label} · конечный сервер".takeIf { selections.optString("${server.id}:target") == keyId },
            "${server.label} · промежуточный узел".takeIf { selections.optString("${server.id}:gateway") == keyId }
        ) + server.additionalHops.mapIndexedNotNull { index, hop ->
            "${server.label} · переход ${index + 2} · ${hop.endpoint.host}"
                .takeIf { selections.optString(keySlot(server.id, index + 1)) == keyId }
        } }
    }

    fun forgetKeySelections(keyId: String): Boolean = synchronized(lock) {
        val selections = JSONObject(preferences.getString("ssh_key_selections_v1", "{}") ?: "{}")
        val keys = selections.keys().asSequence().toList()
        for (slot in keys) if (selections.optString(slot) == keyId) selections.remove(slot)
        return preferences.edit().putString("ssh_key_selections_v1", selections.toString()).commit()
    }

    fun pin(id: String, gateway: Boolean = false): String? = all().firstOrNull { it.id == id }?.let {
        if (gateway) it.jumpPinnedKey else it.pinnedKey
    }

    fun setPin(id: String, pinnedKey: String?, gateway: Boolean = false): Boolean =
        setRoutePin(id, pinnedKey, if (gateway) 0 else null)

    internal fun setRoutePin(id: String, pinnedKey: String?, hop: Int?): Boolean = synchronized(lock) {
        val hosts = all()
        val server = hosts.firstOrNull { it.id == id } ?: return false
        if (hop != null && hop !in server.route.indices) return false
        return save(hosts.map {
            if (it.id != id) it else when (hop) {
                null -> it.copy(pinnedKey = pinnedKey)
                0 -> it.copy(jumpPinnedKey = pinnedKey)
                else -> it.copy(additionalHops = it.additionalHops.mapIndexed { index, node ->
                    if (index + 1 == hop) node.copy(pinnedKey = pinnedKey) else node
                })
            }
        })
    }

    internal fun approveRoutePin(id: String, pinnedKey: String, hop: Int?): Boolean = synchronized(lock) {
        val server = all().firstOrNull { it.id == id } ?: return false
        val previous = if (hop == null) server.pinnedKey else
            server.route.getOrNull(hop)?.pinnedKey
        previous == pinnedKey || previous == null && setRoutePin(id, pinnedKey, hop)
    }

    private fun save(hosts: List<SavedServer>): Boolean {
        return preferences.edit()
            .putString(key, encode(hosts.filterNot { it.hasOrderedRoute }).toString())
            .putString(orderedKey, encode(hosts.filter { it.hasOrderedRoute }).toString())
            .commit()
    }

    private fun encode(hosts: List<SavedServer>): JSONArray {
        val array = JSONArray()
        hosts.forEach { server ->
            array.put(JSONObject().apply {
                put("id", server.id)
                put("label", server.label)
                put("host", server.endpoint.host)
                put("port", server.endpoint.port)
                put("username", server.endpoint.username)
                put("pinnedKey", server.pinnedKey ?: "")
                server.jumpEndpoint?.let { jump ->
                    put("jump", JSONObject().apply {
                        put("host", jump.host)
                        put("port", jump.port)
                        put("username", jump.username)
                        put("pinnedKey", server.jumpPinnedKey ?: "")
                    })
                }
                if (server.hasOrderedRoute) put("hops", JSONArray().apply {
                    server.additionalHops.forEach { hop -> put(JSONObject().apply {
                        put("host", hop.endpoint.host)
                        put("port", hop.endpoint.port)
                        put("username", hop.endpoint.username)
                        put("pinnedKey", hop.pinnedKey ?: "")
                    }) }
                })
            })
        }
        return array
    }

    private fun JSONObject.readPin(): String? = optString("pinnedKey").takeIf { it.isNotEmpty() }

    private fun keySlot(id: String, hop: Int?): String = "$id:${when (hop) {
        null -> "target"
        0 -> "gateway"
        else -> "hop-$hop"
    }}"

    private companion object { val lock = Any() }
}
