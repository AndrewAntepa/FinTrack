package com.andrew.fintrack.pc.view;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class GoalTransferDialogTest {
    @Test
    public void acceptsValidDeposit() {
        assertNull(GoalTransferDialog.validate(true, 1_000, 0));
        assertNull(GoalTransferDialog.validate(true, 1_000, 5_000));
    }

    @Test
    public void acceptsWithdrawWithinSavedAmount() {
        assertNull(GoalTransferDialog.validate(false, 5_000, 5_000));
        assertNull(GoalTransferDialog.validate(false, 1, 5_000));
    }

    @Test
    public void rejectsWithdrawAboveSavedAmount() {
        assertTrue(GoalTransferDialog.validate(false, 5_001, 5_000) != null);
    }

    @Test
    public void rejectsNonPositiveAmount() {
        assertTrue(GoalTransferDialog.validate(true, 0, 5_000) != null);
        assertTrue(GoalTransferDialog.validate(true, -1, 5_000) != null);
        assertTrue(GoalTransferDialog.validate(false, 0, 5_000) != null);
    }
}
