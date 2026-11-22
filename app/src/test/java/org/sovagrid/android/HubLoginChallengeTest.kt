/* SPDX-License-Identifier: MIT
 * Copyright (C) 2026 Jigokuraku01
 */
package org.sovagrid.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HubLoginChallengeTest {
    private val id = "A_".repeat(21) + "B"
    private val fields = mapOf("id" to id, "expires_at" to 1_800_000_000, "methods" to listOf("totp", "recovery_code"))

    @Test fun challengeIsParsedWithoutLeakingIdThroughToString() {
        val challenge = HubLoginChallenge.parse(mapOf("challenge" to fields))
        assertEquals(id, challenge.id)
        assertEquals(1_800_000_000L, challenge.expiresAt)
        assertFalse(challenge.toString().contains(id))
    }

    @Test fun incompleteOrMixedLoginRepliesFailClosed() {
        val replies = listOf(
            mapOf("challenge" to fields, "token" to "unexpected"),
            mapOf("challenge" to (fields - "methods")),
            mapOf("challenge" to (fields + ("id" to "short"))),
            mapOf("challenge" to (fields + ("expires_at" to "1800000000"))),
            mapOf("challenge" to (fields + ("methods" to listOf("totp", "other"))))
        )
        for (reply in replies) assertThrows(HubLoginProtocolException::class.java) { HubLoginChallenge.parse(reply) }
    }

    @Test fun methodsAcceptOnlyWireFormats() {
        assertTrue(HubCodeMethod.TOTP.accepts("000123"))
        assertFalse(HubCodeMethod.TOTP.accepts("١٢٣٤٥٦"))
        assertTrue(HubCodeMethod.RECOVERY.accepts("01234567-89ABCDEF-01234567-89ABCDEF"))
        assertTrue(HubCodeMethod.RECOVERY.accepts("0123456789abcdef0123456789abcdef"))
        assertFalse(HubCodeMethod.RECOVERY.accepts("01234567-89ABCDEF-01234567-89ABCDEG"))
    }
}
