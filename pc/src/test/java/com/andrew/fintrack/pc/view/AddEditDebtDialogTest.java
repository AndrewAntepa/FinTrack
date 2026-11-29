package com.andrew.fintrack.pc.view;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AddEditDebtDialogTest {
    @Test
    public void acceptsValidDebt() {
        assertNull(AddEditDebtDialog.validate("Alice", 50_000));
        assertNull(AddEditDebtDialog.validate("  Bob  ", 1));
    }

    @Test
    public void rejectsEmptyCounterparty() {
        assertTrue(AddEditDebtDialog.validate(null, 50_000) != null);
        assertTrue(AddEditDebtDialog.validate("   ", 50_000) != null);
    }

    @Test
    public void rejectsNonPositiveAmount() {
        assertTrue(AddEditDebtDialog.validate("Alice", 0) != null);
        assertTrue(AddEditDebtDialog.validate("Alice", -100) != null);
    }

    @Test
    public void mapsDirectionLabels() {
        assertEquals("Я должен", AddEditDebtDialog.directionLabel("i_owe"));
        assertEquals("Мне должны", AddEditDebtDialog.directionLabel("owed_to_me"));
    }
}
