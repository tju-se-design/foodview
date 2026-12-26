package com.foodview.account.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PasswordPolicyTest {
    @Test
    void rejectsMissingBlankAndOutOfRangeValues() {
        assertFalse(PasswordPolicy.accepts(null));
        assertFalse(PasswordPolicy.accepts(""));
        assertFalse(PasswordPolicy.accepts(" ".repeat(8)));
        assertFalse(PasswordPolicy.accepts("x".repeat(7)));
        assertTrue(PasswordPolicy.accepts("x".repeat(8)));
        assertTrue(PasswordPolicy.accepts("x".repeat(64)));
        assertFalse(PasswordPolicy.accepts("x".repeat(65)));
    }

    @Test
    void bcryptCapCountsUtf8BytesIncludingSupplementaryCharacters() {
        for (String boundary : new String[]{"餐".repeat(24), "🍚".repeat(18)}) {
            assertTrue(PasswordPolicy.accepts(boundary));
            assertFalse(PasswordPolicy.accepts(boundary + "x"));
        }
    }
}
