package com.andrew.fintrack.pc.view;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.andrew.fintrack.pc.network.dto.AccountDto;

import org.junit.Test;

public class TransferDialogTest {
    private static AccountDto account(String id, String name, String type, long balanceMinor) {
        return new AccountDto(id, name, type, balanceMinor);
    }

    @Test
    public void acceptsValidTransfer() {
        AccountDto cash = account("a1", "Cash", "cash", 100_000);
        AccountDto bank = account("a2", "Bank", "bank", 0);
        assertNull(TransferDialog.validate(cash, bank, 1_000));
    }

    @Test
    public void rejectsSameAccount() {
        AccountDto cash = account("a1", "Cash", "cash", 100_000);
        String error = TransferDialog.validate(cash, cash, 1_000);
        assertTrue(error != null && error.contains("отличаться"));
    }

    @Test
    public void rejectsCreditCardSource() {
        AccountDto credit = account("c1", "Credit", "credit_card", 50_000);
        AccountDto cash = account("a1", "Cash", "cash", 100_000);
        String error = TransferDialog.validate(credit, cash, 1_000);
        assertTrue(error != null && error.contains("кредитной карты"));
    }

    @Test
    public void rejectsNonPositiveAmount() {
        AccountDto cash = account("a1", "Cash", "cash", 100_000);
        AccountDto bank = account("a2", "Bank", "bank", 0);
        assertTrue(TransferDialog.validate(cash, bank, 0) != null);
        assertTrue(TransferDialog.validate(cash, bank, -100) != null);
    }

    @Test
    public void requiresBothAccounts() {
        AccountDto cash = account("a1", "Cash", "cash", 100_000);
        assertTrue(TransferDialog.validate(null, cash, 1_000) != null);
        assertTrue(TransferDialog.validate(cash, null, 1_000) != null);
        assertEquals(100_000, cash.getBalanceMinor());
    }
}
