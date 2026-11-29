package com.andrew.fintrack.pc.view;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.andrew.fintrack.pc.network.dto.AccountDto;

import org.junit.Test;

public class DebtRepaymentDialogTest {
    private static AccountDto account() {
        return new AccountDto("a1", "Cash", "cash", 100_000);
    }

    @Test
    public void acceptsValidRepayment() {
        assertNull(DebtRepaymentDialog.validate(account(), 10_000, 50_000));
        assertNull(DebtRepaymentDialog.validate(account(), 50_000, 50_000));
    }

    @Test
    public void rejectsMissingAccount() {
        assertTrue(DebtRepaymentDialog.validate(null, 1_000, 50_000) != null);
    }

    @Test
    public void rejectsNonPositiveAmount() {
        assertTrue(DebtRepaymentDialog.validate(account(), 0, 50_000) != null);
        assertTrue(DebtRepaymentDialog.validate(account(), -1, 50_000) != null);
    }

    @Test
    public void rejectsOverpayment() {
        assertTrue(DebtRepaymentDialog.validate(account(), 50_001, 50_000) != null);
    }
}
