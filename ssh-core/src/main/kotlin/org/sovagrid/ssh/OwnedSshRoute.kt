/* SPDX-License-Identifier: MIT
 * Copyright (C) 2026 Jigokuraku01
 */
package org.sovagrid.ssh

import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.connection.channel.direct.DirectConnection
import java.util.concurrent.atomic.AtomicBoolean

/** Owns the target and every transport needed to reach it. */
internal class OwnedSshRoute : AutoCloseable {
    private class Node(val client: SSHClient, var outgoing: DirectConnection? = null)

    private val nodes = ArrayList<Node>()
    private val closed = AtomicBoolean(false)
    val client: SSHClient get() = nodes.last().client
    val isConnected: Boolean get() = !closed.get() && nodes.all { it.client.isConnected }

    /** Append during setup, before handing the route to its caller. */
    fun connect(client: SSHClient, endpoint: Endpoint) {
        val previous = nodes.lastOrNull()
        nodes.add(Node(client))
        if (previous == null) {
            client.connect(endpoint.host, endpoint.port)
        } else {
            // The preceding server opens this TCP connection in its own network.
            val channel = previous.client.newDirectConnection(endpoint.host, endpoint.port)
            previous.outgoing = channel
            client.connectVia(channel)
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        for (node in nodes.asReversed()) {
            runCatching { node.outgoing?.close() }
            runCatching { node.client.disconnect() }
        }
    }
}
