package com.andrew.fintrack;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MainActivitySyncTest {
    @Test
    public void refreshesAfterPullOrManualRequest() {
        assertTrue(MainActivity.shouldRefreshAfterSync(1, false));
        assertTrue(MainActivity.shouldRefreshAfterSync(10, false));
        assertTrue(MainActivity.shouldRefreshAfterSync(0, true));
        assertFalse(MainActivity.shouldRefreshAfterSync(0, false));
    }
}
