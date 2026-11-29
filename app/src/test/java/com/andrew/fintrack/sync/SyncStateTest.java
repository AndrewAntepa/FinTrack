package com.andrew.fintrack.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SyncStateTest {
    @Test
    public void updatesStatusAndCounters() {
        SyncState state = SyncState.getInstance();

        state.setSyncing();
        assertEquals(SyncState.Status.SYNCING, state.getStatus());

        state.setSuccess(2, 3);
        assertEquals(SyncState.Status.SUCCESS, state.getStatus());
        assertEquals(2, state.getLastPushCount());
        assertEquals(3, state.getLastPullCount());
        assertTrue(state.getLastSyncAt() > 0);
        assertNull(state.getLastError());

        state.setError("boom");
        assertEquals(SyncState.Status.ERROR, state.getStatus());
        assertEquals("boom", state.getLastError());

        state.setOffline();
        assertEquals(SyncState.Status.OFFLINE, state.getStatus());

        state.setNotPaired();
        assertEquals(SyncState.Status.NOT_PAIRED, state.getStatus());
    }

    @Test
    public void notifiesListenersOnSuccessAndStopsAfterRemoval() {
        SyncState state = SyncState.getInstance();
        final SyncState.Status[] lastStatus = {null};
        final int[] lastCounts = {0, 0};
        final long[] lastSyncAt = {0};
        SyncState.Listener listener = (status, syncAt, pushCount, pullCount) -> {
            lastStatus[0] = status;
            lastSyncAt[0] = syncAt;
            lastCounts[0] = pushCount;
            lastCounts[1] = pullCount;
        };

        state.addListener(listener);
        try {
            state.setSuccess(4, 5);

            assertEquals(SyncState.Status.SUCCESS, lastStatus[0]);
            assertEquals(4, lastCounts[0]);
            assertEquals(5, lastCounts[1]);
            assertTrue(lastSyncAt[0] > 0);
        } finally {
            state.removeListener(listener);
        }

        state.setOffline();
        assertEquals(SyncState.Status.SUCCESS, lastStatus[0]);
    }
}
