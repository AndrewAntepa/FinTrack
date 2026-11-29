package com.andrew.fintrack.sync;

public class SyncResult {
    private int lastPushCount;
    private int lastPullCount;
    private String lastError;
    private long lastSyncAt;
    private boolean retry;
    private boolean unauthorized;

    public int getLastPushCount() {
        return lastPushCount;
    }

    public void setLastPushCount(int lastPushCount) {
        this.lastPushCount = lastPushCount;
    }

    public int getLastPullCount() {
        return lastPullCount;
    }

    public void setLastPullCount(int lastPullCount) {
        this.lastPullCount = lastPullCount;
    }

    public String getLastError() {
        return lastError;
    }

    public void setLastError(String lastError) {
        this.lastError = lastError;
    }

    public long getLastSyncAt() {
        return lastSyncAt;
    }

    public void setLastSyncAt(long lastSyncAt) {
        this.lastSyncAt = lastSyncAt;
    }

    public boolean isRetry() {
        return retry;
    }

    public void setRetry(boolean retry) {
        this.retry = retry;
    }

    public boolean isUnauthorized() {
        return unauthorized;
    }

    public void setUnauthorized(boolean unauthorized) {
        this.unauthorized = unauthorized;
    }
}
