/* SPDX-License-Identifier: MIT
 * Copyright (C) 2026 Jigokuraku01
 */
package org.sovagrid.ssh

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.net.HttpURLConnection
import java.net.URI
import java.net.Socket
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64

/** Optional fixture with two independent SSH listeners, keys and credentials. */
class PanelJumpIntegrationTest {
    private data class Fixture(
        val gateway: Endpoint, val home: Endpoint,
        val gatewayPem: String, val homePem: String
    ) {
        fun gatewayAuth() = Authentication.PrivateKey(gatewayPem, charArrayOf())
        fun homeAuth() = Authentication.PrivateKey(homePem, charArrayOf())
    }

    private fun fixture(): Fixture {
        val names = listOf(
            "SOVAGRID_TEST_PANEL_GATEWAY_PORT", "SOVAGRID_TEST_PANEL_HOME_PORT",
            "SOVAGRID_TEST_PANEL_USER", "SOVAGRID_TEST_PANEL_GATEWAY_KEY_PATH",
            "SOVAGRID_TEST_PANEL_HOME_KEY_PATH"
        )
        assumeTrue(names.all { !System.getenv(it).isNullOrBlank() }, "Two-hop local SSH fixture unavailable")
        fun setting(name: String) = requireNotNull(System.getenv(name))
        val user = setting("SOVAGRID_TEST_PANEL_USER")
        return Fixture(
            Endpoint("127.0.0.1", setting("SOVAGRID_TEST_PANEL_GATEWAY_PORT").toInt(), user),
            Endpoint("127.0.0.1", setting("SOVAGRID_TEST_PANEL_HOME_PORT").toInt(), user),
            Files.readString(Path.of(setting("SOVAGRID_TEST_PANEL_GATEWAY_KEY_PATH"))),
            Files.readString(Path.of(setting("SOVAGRID_TEST_PANEL_HOME_KEY_PATH")))
        )
    }

    private fun assertFixturePanel(panel: LocalForwardConnection) {
        val response = URI("http://127.0.0.1:${panel.localPort}/sovagrid/monitoring/").toURL().openConnection() as HttpURLConnection
        response.connectTimeout = 5_000
        response.readTimeout = 5_000
        try {
            assertEquals(200, response.responseCode)
            assertTrue(response.inputStream.bufferedReader().use { it.readText() }.contains("SOVAGRID_HOME_PANEL_FIXTURE"))
        } finally {
            response.disconnect()
        }
    }

    @Test fun vpsRouteRemainsDirectAndBootstrapUsesVps() {
        val f = fixture()
        val core = SshClientCore()
        val gatewayPin = core.probe(f.gateway).wireBase64
        core.openHubPanel(f.gateway, gatewayPin, f.gatewayAuth()).use { panel ->
            assertFixturePanel(panel)
            val password = panel.readBootstrapPassword()
            try {
                assertArrayEquals("VpsFixturePassword_0123456789".toCharArray(), password)
            } finally {
                password.fill('\u0000')
            }
        }
    }

    @Test fun fullPanelAndBootstrapComeFromVerifiedHome() {
        val f = fixture()
        val core = SshClientCore()
        val gatewayPin = core.probe(f.gateway).wireBase64
        val homePin = core.probe(f.home, JumpHost(f.gateway, gatewayPin, f.gatewayAuth())).wireBase64
        assertTrue(gatewayPin != homePin, "The fixture must use distinct host keys")

        val panel = core.openHubPanel(f.home, homePin, f.homeAuth(),
            JumpHost(f.gateway, gatewayPin, f.gatewayAuth()))
        val localPort = panel.localPort
        val routeField = LocalForwardConnection::class.java.getDeclaredField("route")
        routeField.isAccessible = true
        val route = routeField.get(panel) as OwnedSshRoute
        assertTrue(route.isConnected)
        panel.use {
            assertFixturePanel(panel)
            val password = panel.readBootstrapPassword()
            try {
                assertArrayEquals("FixturePassword_0123456789".toCharArray(), password)
            } finally {
                password.fill('\u0000')
            }
        }
        assertFalse(panel.isOpen)
        assertFalse(route.client.isConnected)
        assertFalse(route.isConnected)
        assertThrows(IOException::class.java) {
            Socket("127.0.0.1", localPort).use { }
        }
    }

    @Test fun orderedRouteUsesBothPinnedHops() {
        val f = fixture()
        val relayPort = System.getenv("SOVAGRID_TEST_PANEL_RELAY_PORT")
        val relayKeyPath = System.getenv("SOVAGRID_TEST_PANEL_RELAY_KEY_PATH")
        assumeTrue(!relayPort.isNullOrBlank() && !relayKeyPath.isNullOrBlank(), "Second SSH hop unavailable")
        val relay = Endpoint("127.0.0.1", requireNotNull(relayPort).toInt(), f.gateway.username)
        val relayPem = Files.readString(Path.of(requireNotNull(relayKeyPath)))
        val core = SshClientCore()
        val gatewayPin = core.probe(f.gateway).wireBase64
        fun gateway() = JumpHost(f.gateway, gatewayPin, f.gatewayAuth())
        val relayPin = core.probe(relay, gateway()).wireBase64
        fun secondHop(pin: String) = JumpHost(relay, pin, Authentication.PrivateKey(relayPem, charArrayOf()))
        val homePin = core.probe(f.home, listOf(gateway(), secondHop(relayPin))).wireBase64
        assertEquals(3, setOf(gatewayPin, relayPin, homePin).size)
        core.openHubPanel(f.home, homePin, f.homeAuth(), listOf(gateway(), secondHop(relayPin))).use {
            assertFixturePanel(it)
        }
        val relayError = assertThrows(HostKeyChangedException::class.java) {
            core.openHubPanel(f.home, homePin, f.homeAuth(), listOf(gateway(), secondHop(gatewayPin)))
        }
        assertEquals(relay, relayError.endpoint)
    }

    @Test fun routeLimitClearsUnusedCredentialsBeforeConnecting() {
        val endpoint = Endpoint("127.0.0.1", 1, "fixture")
        val hops = List(17) { JumpHost(endpoint, "", Authentication.Password(charArrayOf('x'))) }
        val targetAuth = Authentication.Password(charArrayOf('x'))
        val error = assertThrows(IllegalArgumentException::class.java) {
            SshClientCore().openFiles(endpoint, "", targetAuth, hops)
        }
        assertEquals("Too many SSH hops", error.message)
        assertArrayEquals(charArrayOf('\u0000'), targetAuth.secret)
        for (hop in hops) assertArrayEquals(charArrayOf('\u0000'), (hop.authentication as Authentication.Password).secret)
    }

    @Test fun changedKeyAtEitherHopBlocksPanel() {
        val f = fixture()
        val core = SshClientCore()
        val gatewayPin = core.probe(f.gateway).wireBase64
        val homePin = core.probe(f.home, JumpHost(f.gateway, gatewayPin, f.gatewayAuth())).wireBase64
        fun changed(wire: String): String {
            val bytes = Base64.getDecoder().decode(wire)
            bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
            return Base64.getEncoder().encodeToString(bytes)
        }

        val gatewayError = assertThrows(HostKeyChangedException::class.java) {
            core.openHubPanel(f.home, homePin, f.homeAuth(),
                JumpHost(f.gateway, changed(gatewayPin), f.gatewayAuth()))
        }
        assertEquals(f.gateway, gatewayError.endpoint)

        val homeError = assertThrows(HostKeyChangedException::class.java) {
            core.openHubPanel(f.home, changed(homePin), f.homeAuth(),
                JumpHost(f.gateway, gatewayPin, f.gatewayAuth()))
        }
        assertEquals(f.home, homeError.endpoint)
    }
}
