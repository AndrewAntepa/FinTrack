package com.andrew.fintrack.pc.view;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AddEditBudgetDialogTest {
    @Test
    public void acceptsValidBudget() {
        assertNull(AddEditBudgetDialog.validate("Еда", 50_000, 80));
        assertNull(AddEditBudgetDialog.validate("Другое", 1, 1));
        assertNull(AddEditBudgetDialog.validate("Другое", 1, 100));
    }

    @Test
    public void rejectsEmptyCategory() {
        assertTrue(AddEditBudgetDialog.validate(null, 50_000, 80) != null);
        assertTrue(AddEditBudgetDialog.validate("  ", 50_000, 80) != null);
    }

    @Test
    public void rejectsNonPositiveLimit() {
        assertTrue(AddEditBudgetDialog.validate("Еда", 0, 80) != null);
        assertTrue(AddEditBudgetDialog.validate("Еда", -100, 80) != null);
    }

    @Test
    public void rejectsThresholdOutsideRange() {
        assertTrue(AddEditBudgetDialog.validate("Еда", 50_000, 0) != null);
        assertTrue(AddEditBudgetDialog.validate("Еда", 50_000, 101) != null);
    }
}
