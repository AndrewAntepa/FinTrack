package com.andrew.fintrack.network.dto;

import com.google.gson.annotations.SerializedName;

public class SyncCursorDto {
    @SerializedName("updated_at")
    private String updatedAt;

    @SerializedName("id")
    private String id;

    public String getUpdatedAt() {
        return updatedAt;
    }

    public String getId() {
        return id;
    }
}
