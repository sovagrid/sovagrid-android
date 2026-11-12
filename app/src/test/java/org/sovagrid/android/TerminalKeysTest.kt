/* SPDX-License-Identifier: MIT
 * Copyright (C) 2026 Jigokuraku01
 */
package org.sovagrid.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TerminalKeysTest {
    @Test fun mapsCommonControlKeys() {
        assertEquals("\u0003", TerminalKeys.control("c"))
        assertEquals("\u0004", TerminalKeys.control("D"))
        assertEquals("\u001b", TerminalKeys.control("["))
        assertEquals("\u007f", TerminalKeys.control("?"))
    }

    @Test fun doesNotTransformPasteOrArrowSequence() {
        assertNull(TerminalKeys.control("paste"))
        assertNull(TerminalKeys.control("\u001b[A"))
        assertNull(TerminalKeys.control("ж"))
    }
}
