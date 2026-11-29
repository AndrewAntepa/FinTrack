package com.andrew.fintrack.v4.sheets;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AddTransactionValidatorTest {
    private static final double EPS = 0.0001;

    @Test
    public void parsesDotAndCommaAmounts() {
        assertEquals(100.0, AddTransactionValidator.parseAmount("100"), EPS);
        assertEquals(100.5, AddTransactionValidator.parseAmount("100,50"), EPS);
        assertEquals(100.5, AddTransactionValidator.parseAmount("100.50"), EPS);
        assertEquals(1234.99, AddTransactionValidator.parseAmount("1 234,99"), EPS);
    }

    @Test
    public void rejectsEmptyZeroNegativeAndMalformedAmounts() {
        assertTrue(AddTransactionValidator.parseAmount(null) < 0);
        assertTrue(AddTransactionValidator.parseAmount("") < 0);
        assertTrue(AddTransactionValidator.parseAmount("   ") < 0);
        assertTrue(AddTransactionValidator.parseAmount("0") < 0);
        assertTrue(AddTransactionValidator.parseAmount("0,00") < 0);
        assertTrue(AddTransactionValidator.parseAmount("-10") < 0);
        assertTrue(AddTransactionValidator.parseAmount("abc") < 0);
        assertTrue(AddTransactionValidator.parseAmount("1,2,3") < 0);
    }

    @Test
    public void transferRequiresTwoDifferentAccounts() {
        assertTrue(AddTransactionValidator.isValidTransfer(1, 2));
        assertFalse(AddTransactionValidator.isValidTransfer(2, 2));
        assertFalse(AddTransactionValidator.isValidTransfer(0, 2));
        assertFalse(AddTransactionValidator.isValidTransfer(2, 0));
        assertFalse(AddTransactionValidator.isValidTransfer(-1, 2));
    }
}
