package com.andrew.fintrack.network.dto;

import com.google.gson.annotations.SerializedName;

public class SyncPullResponse {
    @SerializedName("changes")
    private SyncChangesDto changes;

    @SerializedName("next_cursor")
    private SyncCursorDto nextCursor;

    @SerializedName("has_more")
    private boolean hasMore;

    @SerializedName("requires_full_resync")
    private boolean requiresFullResync;

    @SerializedName("server_time")
    private String serverTime;

    public SyncChangesDto getChanges() {
        return changes;
    }

    public SyncCursorDto getNextCursor() {
        return nextCursor;
    }

    public boolean isHasMore() {
        return hasMore;
    }

    public boolean isRequiresFullResync() {
        return requiresFullResync;
    }

    public String getServerTime() {
        return serverTime;
    }
}
