package com.andrew.fintrack.pc.view;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.time.LocalDate;

public class AddEditRecurringDialogTest {
    @Test
    public void acceptsValidTemplate() {
        assertNull(AddEditRecurringDialog.validate(50_000, LocalDate.now()));
        assertNull(AddEditRecurringDialog.validate(1, LocalDate.of(2026, 11, 25)));
    }

    @Test
    public void rejectsNonPositiveAmount() {
        assertTrue(AddEditRecurringDialog.validate(0, LocalDate.now()) != null);
        assertTrue(AddEditRecurringDialog.validate(-1, LocalDate.now()) != null);
    }

    @Test
    public void rejectsMissingStartDate() {
        assertTrue(AddEditRecurringDialog.validate(50_000, null) != null);
    }
}
