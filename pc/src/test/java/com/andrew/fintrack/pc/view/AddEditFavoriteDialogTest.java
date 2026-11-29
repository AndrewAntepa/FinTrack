package com.andrew.fintrack.pc.view;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AddEditFavoriteDialogTest {
    @Test
    public void acceptsValidTemplate() {
        assertNull(AddEditFavoriteDialog.validate("Кофе", 35_000));
        assertNull(AddEditFavoriteDialog.validate("Зарплата", 1));
    }

    @Test
    public void rejectsEmptyName() {
        assertTrue(AddEditFavoriteDialog.validate(null, 35_000) != null);
        assertTrue(AddEditFavoriteDialog.validate("   ", 35_000) != null);
    }

    @Test
    public void rejectsNonPositiveAmount() {
        assertTrue(AddEditFavoriteDialog.validate("Кофе", 0) != null);
        assertTrue(AddEditFavoriteDialog.validate("Кофе", -1) != null);
    }
}
