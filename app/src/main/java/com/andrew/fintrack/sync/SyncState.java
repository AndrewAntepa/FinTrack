package com.andrew.fintrack.sync;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Process-wide sync status for the UI. Updated by SyncWorker, observed by
 * MainActivity (immediate refresh) and polled for the toolbar indicator.
 */
public final class SyncState {
    public enum Status {
        IDLE,
        SYNCING,
        SUCCESS,
        ERROR,
        OFFLINE,
        NOT_PAIRED
    }

    /** Called on the thread that changed the state; UI listeners must post to main. */
    public interface Listener {
        void onSyncStateChanged(Status status, long lastSyncAt, int pushCount, int pullCount);
    }

    private static final SyncState INSTANCE = new SyncState();

    private final List<Listener> listeners = new CopyOnWriteArrayList<>();

    private Status status = Status.IDLE;
    private long lastSyncAt;
    private int lastPushCount;
    private int lastPullCount;
    private String lastError;

    private SyncState() {
    }

    public static SyncState getInstance() {
        return INSTANCE;
    }

    public void addListener(Listener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(Listener listener) {
        if (listener != null) {
            listeners.remove(listener);
        }
    }

    public synchronized void setSyncing() {
        status = Status.SYNCING;
        lastError = null;
        notifyListeners();
    }

    public synchronized void setSuccess(int pushCount, int pullCount) {
        status = Status.SUCCESS;
        lastPushCount = pushCount;
        lastPullCount = pullCount;
        lastSyncAt = System.currentTimeMillis();
        lastError = null;
        notifyListeners();
    }

    public synchronized void setError(String message) {
        status = Status.ERROR;
        lastError = message;
        lastSyncAt = System.currentTimeMillis();
        notifyListeners();
    }

    public synchronized void setOffline() {
        status = Status.OFFLINE;
        lastSyncAt = System.currentTimeMillis();
        notifyListeners();
    }

    public synchronized void setNotPaired() {
        status = Status.NOT_PAIRED;
        notifyListeners();
    }

    public synchronized Status getStatus() {
        return status;
    }

    public synchronized long getLastSyncAt() {
        return lastSyncAt;
    }

    public synchronized int getLastPushCount() {
        return lastPushCount;
    }

    public synchronized int getLastPullCount() {
        return lastPullCount;
    }

    public synchronized String getLastError() {
        return lastError;
    }

    private void notifyListeners() {
        for (Listener listener : listeners) {
            try {
                listener.onSyncStateChanged(status, lastSyncAt, lastPushCount, lastPullCount);
            } catch (RuntimeException ignored) {
                // A broken listener must not break sync bookkeeping.
            }
        }
    }
}
