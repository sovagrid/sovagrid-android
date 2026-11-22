/* SPDX-License-Identifier: MIT
 * Copyright (C) 2026 Jigokuraku01
 */
package org.sovagrid.android

import java.io.IOException

internal sealed interface HubLoginResult {
    class SignedIn(val session: HubSession) : HubLoginResult
    class NeedsCode(val challenge: HubLoginChallenge) : HubLoginResult
}

internal enum class HubCodeMethod(val wire: String) {
    TOTP("totp"),
    RECOVERY("recovery_code");

    fun accepts(code: CharSequence): Boolean = when (this) {
        TOTP -> TOTP_PATTERN.matches(code)
        RECOVERY -> RECOVERY_PATTERN.matches(code)
    }

    companion object {
        private val TOTP_PATTERN = Regex("[0-9]{6}")
        private val RECOVERY_PATTERN = Regex("[0-9a-fA-F]{32}|[0-9a-fA-F]{8}(-[0-9a-fA-F]{8}){3}")
    }
}

internal class HubLoginChallenge private constructor(val id: String, val expiresAt: Long) {
    companion object {
        private val CHALLENGE_ID = Regex("[A-Za-z0-9_-]{43}")
        private val METHODS = HubCodeMethod.entries.map { it.wire }

        fun parse(payload: Map<String, Any?>): HubLoginChallenge {
            if (payload.keys != setOf("challenge")) throw HubLoginProtocolException()
            val challenge = payload["challenge"] as? Map<*, *> ?: throw HubLoginProtocolException()
            val id = challenge["id"] as? String ?: throw HubLoginProtocolException()
            val expiry = when (val value = challenge["expires_at"]) {
                is Int -> value.toLong()
                is Long -> value
                else -> throw HubLoginProtocolException()
            }
            if (!CHALLENGE_ID.matches(id) || expiry !in 1L..253_402_300_799L ||
                challenge["methods"] != METHODS) throw HubLoginProtocolException()
            return HubLoginChallenge(id, expiry)
        }
    }
}

internal class HubLoginProtocolException : IOException("Hub вернул некорректный запрос кода.")
