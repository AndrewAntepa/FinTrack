package com.andrew.fintrack.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PairingValidationTest {
    @Test
    public void normalizesCode() {
        assertEquals("ABCD2345", PairingActivity.normalizeCode(" abcd2345 "));
        assertEquals("", PairingActivity.normalizeCode(null));
    }

    @Test
    public void acceptsValidCodes() {
        assertTrue(PairingActivity.isValidCode("ABCD2345"));
        assertTrue(PairingActivity.isValidCode("abcd2345"));
        assertTrue(PairingActivity.isValidCode("23456789"));
        assertTrue(PairingActivity.isValidCode("ABCDEFGH"));
    }

    @Test
    public void rejectsWrongLength() {
        assertFalse(PairingActivity.isValidCode(""));
        assertFalse(PairingActivity.isValidCode("ABCD234"));
        assertFalse(PairingActivity.isValidCode("ABCD23456"));
    }

    @Test
    public void rejectsAmbiguousCharacters() {
        assertFalse(PairingActivity.isValidCode("ABCD0234"));
        assertFalse(PairingActivity.isValidCode("ABCD1234"));
        assertFalse(PairingActivity.isValidCode("ABCDO234"));
        assertFalse(PairingActivity.isValidCode("ABCDI234"));
        assertFalse(PairingActivity.isValidCode("ABCDL234"));
    }

    @Test
    public void rejectsOtherCharacters() {
        assertFalse(PairingActivity.isValidCode("ABCD-234"));
        assertFalse(PairingActivity.isValidCode("ABCD 234"));
        assertFalse(PairingActivity.isValidCode("ABCD234!"));
    }
}
