package com.andrew.fintrack.pc.view;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.andrew.fintrack.pc.network.dto.TransactionDto;

import org.junit.Test;

public class TransactionsViewTest {
    @Test
    public void allowsDeleteAndVoidOnlyForExpenseAndIncome() {
        assertTrue(TransactionsView.canModify(transaction("expense")));
        assertTrue(TransactionsView.canModify(transaction("income")));
        assertFalse(TransactionsView.canModify(transaction("transfer")));
        assertFalse(TransactionsView.canModify(transaction("credit_payment")));
        assertFalse(TransactionsView.canModify(null));
    }

    private static TransactionDto transaction(String type) {
        // TransactionDto is populated by Gson and has no setters.
        return new com.google.gson.Gson().fromJson("{\"type\":\"" + type + "\"}", TransactionDto.class);
    }
}
