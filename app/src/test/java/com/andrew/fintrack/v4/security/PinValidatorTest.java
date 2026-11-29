package com.andrew.fintrack.v4.security;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class PinValidatorTest {

    @Test
    public void acceptsExactlyFourDigits() {
        assertTrue(PinValidator.isFourDigits("1234"));
        assertTrue(PinValidator.isFourDigits("0000"));
    }

    @Test
    public void rejectsWrongLength() {
        assertFalse(PinValidator.isFourDigits("123"));
        assertFalse(PinValidator.isFourDigits("12345"));
        assertFalse(PinValidator.isFourDigits(""));
        assertFalse(PinValidator.isFourDigits(null));
    }

    @Test
    public void rejectsNonDigits() {
        assertFalse(PinValidator.isFourDigits("12a4"));
        assertFalse(PinValidator.isFourDigits("12 4"));
        assertFalse(PinValidator.isFourDigits("١٢٣٤"));
    }

    @Test
    public void setupAcceptsMatchingPins() {
        PinValidator.Result result = PinValidator.validateSetup("1234", "1234");

        assertTrue(result.isValid());
        assertNull(result.getOldPinError());
        assertNull(result.getNewPinError());
        assertNull(result.getConfirmationError());
    }

    @Test
    public void setupRejectsMismatch() {
        PinValidator.Result result = PinValidator.validateSetup("1234", "4321");

        assertFalse(result.isValid());
        assertNull(result.getNewPinError());
        assertNotNull(result.getConfirmationError());
    }

    @Test
    public void setupRejectsShortPin() {
        PinValidator.Result result = PinValidator.validateSetup("123", "123");

        assertFalse(result.isValid());
        assertNotNull(result.getNewPinError());
    }

    @Test
    public void changeAcceptsValidOldAndNewPins() {
        PinValidator.Result result = PinValidator.validateChange("1111", "2222", "2222");

        assertTrue(result.isValid());
        assertNull(result.getOldPinError());
        assertNull(result.getNewPinError());
        assertNull(result.getConfirmationError());
    }

    @Test
    public void changeRejectsInvalidOldPin() {
        PinValidator.Result result = PinValidator.validateChange("11", "2222", "2222");

        assertFalse(result.isValid());
        assertNotNull(result.getOldPinError());
    }

    @Test
    public void changeRejectsMismatchedConfirmation() {
        PinValidator.Result result = PinValidator.validateChange("1111", "2222", "3333");

        assertFalse(result.isValid());
        assertNull(result.getNewPinError());
        assertNotNull(result.getConfirmationError());
    }

    @Test
    public void changeRejectsInvalidNewPin() {
        PinValidator.Result result = PinValidator.validateChange("1111", "22", "22");

        assertFalse(result.isValid());
        assertNotNull(result.getNewPinError());
    }
}
