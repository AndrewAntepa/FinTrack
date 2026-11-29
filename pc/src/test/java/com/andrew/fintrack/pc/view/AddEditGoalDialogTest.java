package com.andrew.fintrack.pc.view;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.andrew.fintrack.pc.network.dto.AccountDto;

import org.junit.Test;

public class AddEditGoalDialogTest {
    private static AccountDto account(String id, String type) {
        return new AccountDto(id, "Account " + id, type, 100_000);
    }

    @Test
    public void acceptsValidGoalWithoutInitialAmount() {
        assertNull(AddEditGoalDialog.validate("Отпуск", 100_000, 0, null));
    }

    @Test
    public void acceptsValidGoalWithInitialAmount() {
        AccountDto cash = account("a1", "cash");
        assertNull(AddEditGoalDialog.validate("Отпуск", 100_000, 10_000, cash));
    }

    @Test
    public void rejectsEmptyName() {
        assertTrue(AddEditGoalDialog.validate(null, 100_000, 0, null) != null);
        assertTrue(AddEditGoalDialog.validate("  ", 100_000, 0, null) != null);
    }

    @Test
    public void rejectsNonPositiveTarget() {
        assertTrue(AddEditGoalDialog.validate("Отпуск", 0, 0, null) != null);
        assertTrue(AddEditGoalDialog.validate("Отпуск", -1, 0, null) != null);
    }

    @Test
    public void rejectsNegativeInitialAmount() {
        assertTrue(AddEditGoalDialog.validate("Отпуск", 100_000, -1, null) != null);
    }

    @Test
    public void requiresOrdinaryAccountForInitialAmount() {
        assertTrue(AddEditGoalDialog.validate("Отпуск", 100_000, 10_000, null) != null);
        assertTrue(AddEditGoalDialog.validate("Отпуск", 100_000, 10_000,
                account("c1", "credit_card")) != null);
    }
}
