package com.andrew.fintrack.pc.view;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.andrew.fintrack.pc.network.dto.AccountDto;

import org.junit.Test;

public class CreditPaymentDialogTest {
    private static AccountDto account(String id, String name, String type, long balanceMinor) {
        return new AccountDto(id, name, type, balanceMinor);
    }

    @Test
    public void acceptsValidRepayment() {
        AccountDto cash = account("a1", "Cash", "cash", 100_000);
        AccountDto credit = account("c1", "Credit", "credit_card", 50_000);
        assertNull(CreditPaymentDialog.validate(cash, credit, 20_000));
    }

    @Test
    public void acceptsFullDebtRepayment() {
        AccountDto cash = account("a1", "Cash", "cash", 100_000);
        AccountDto credit = account("c1", "Credit", "credit_card", 50_000);
        assertNull(CreditPaymentDialog.validate(cash, credit, 50_000));
    }

    @Test
    public void rejectsOverpayment() {
        AccountDto cash = account("a1", "Cash", "cash", 100_000);
        AccountDto credit = account("c1", "Credit", "credit_card", 50_000);
        String error = CreditPaymentDialog.validate(cash, credit, 50_001);
        assertTrue(error != null && error.contains("превышать"));
    }

    @Test
    public void rejectsZeroDebt() {
        AccountDto cash = account("a1", "Cash", "cash", 100_000);
        AccountDto credit = account("c1", "Credit", "credit_card", 0);
        String error = CreditPaymentDialog.validate(cash, credit, 1_000);
        assertTrue(error != null && error.contains("задолженности"));
    }

    @Test
    public void rejectsNonCreditTarget() {
        AccountDto cash = account("a1", "Cash", "cash", 100_000);
        AccountDto bank = account("a2", "Bank", "bank", 0);
        String error = CreditPaymentDialog.validate(cash, bank, 1_000);
        assertTrue(error != null && error.contains("не является кредитной"));
    }

    @Test
    public void rejectsCreditCardSource() {
        AccountDto credit = account("c1", "Credit", "credit_card", 50_000);
        AccountDto otherCredit = account("c2", "Credit 2", "credit_card", 10_000);
        String error = CreditPaymentDialog.validate(credit, otherCredit, 1_000);
        assertTrue(error != null && error.contains("обычным счётом"));
    }

    @Test
    public void rejectsNonPositiveAmount() {
        AccountDto cash = account("a1", "Cash", "cash", 100_000);
        AccountDto credit = account("c1", "Credit", "credit_card", 50_000);
        assertTrue(CreditPaymentDialog.validate(cash, credit, 0) != null);
        assertTrue(CreditPaymentDialog.validate(cash, credit, -1) != null);
    }
}
