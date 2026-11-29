package com.andrew.fintrack.v4.accounts;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class AccountFormValidatorTest {

    @Test
    public void validBankAccountParsesCommaBalance() {
        AccountFormValidator result = AccountFormValidator.validate(
                "Основной счёт", "1 234,56", "", false, false, 0);

        assertTrue(result.isValid());
        assertNull(result.getNameError());
        assertNull(result.getBalanceError());
        assertNull(result.getLimitError());
        assertEquals(1234.56, result.getBalance(), 0.001);
        assertEquals(0, result.getCreditLimit(), 0.001);
    }

    @Test
    public void blankNameIsRejected() {
        AccountFormValidator result = AccountFormValidator.validate(
                "   ", "100", "", false, false, 0);

        assertFalse(result.isValid());
        assertNotNull(result.getNameError());
    }

    @Test
    public void negativeBalanceIsRejected() {
        AccountFormValidator result = AccountFormValidator.validate(
                "Карта", "-10", "", false, false, 0);

        assertFalse(result.isValid());
        assertNotNull(result.getBalanceError());
    }

    @Test
    public void nonNumericBalanceIsRejected() {
        AccountFormValidator result = AccountFormValidator.validate(
                "Карта", "abc", "", false, false, 0);

        assertFalse(result.isValid());
        assertNotNull(result.getBalanceError());
    }

    @Test
    public void emptyBalanceMeansZero() {
        AccountFormValidator result = AccountFormValidator.validate(
                "Наличные", "", "", false, false, 0);

        assertTrue(result.isValid());
        assertEquals(0, result.getBalance(), 0.001);
    }

    @Test
    public void creditCardRequiresPositiveLimit() {
        assertNotNull(AccountFormValidator.validate(
                "Кредитка", "0", "", true, false, 0).getLimitError());
        assertNotNull(AccountFormValidator.validate(
                "Кредитка", "0", "0", true, false, 0).getLimitError());
        assertNotNull(AccountFormValidator.validate(
                "Кредитка", "0", "abc", true, false, 0).getLimitError());
    }

    @Test
    public void creditCardDebtCannotExceedLimit() {
        AccountFormValidator result = AccountFormValidator.validate(
                "Кредитка", "60000", "50000", true, false, 0);

        assertFalse(result.isValid());
        assertNotNull(result.getBalanceError());
        assertEquals(50000, result.getCreditLimit(), 0.001);
    }

    @Test
    public void validCreditCardParsesLimit() {
        AccountFormValidator result = AccountFormValidator.validate(
                "Кредитка", "10 000", "50 000", true, false, 0);

        assertTrue(result.isValid());
        assertEquals(10000, result.getBalance(), 0.001);
        assertEquals(50000, result.getCreditLimit(), 0.001);
    }

    @Test
    public void editingIgnoresReadOnlyBalance() {
        AccountFormValidator result = AccountFormValidator.validate(
                "Карта", "-100", "", false, true, 0);

        assertTrue(result.isValid());
        assertEquals(0, result.getBalance(), 0.001);
    }

    @Test
    public void editingCreditCardRejectsLimitBelowCurrentDebt() {
        AccountFormValidator result = AccountFormValidator.validate(
                "Кредитка", "5000", "4000", true, true, 5000);

        assertFalse(result.isValid());
        assertNotNull(result.getLimitError());
    }

    @Test
    public void editingCreditCardAcceptsLimitEqualToDebt() {
        AccountFormValidator result = AccountFormValidator.validate(
                "Кредитка", "5000", "5000", true, true, 5000);

        assertTrue(result.isValid());
    }

    @Test
    public void parseAmountHandlesSpacesAndComma() {
        assertEquals(Double.valueOf(1234.56), AccountFormValidator.parseAmount(" 1 234,56 "));
        assertEquals(Double.valueOf(0), AccountFormValidator.parseAmount(""));
        assertNull(AccountFormValidator.parseAmount("10,0,0"));
    }
}
