package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class GoalDto {
    @SerializedName("id")
    private String id;

    @SerializedName("name")
    private String name;

    @SerializedName("target_amount_minor")
    private long targetAmountMinor;

    @SerializedName("saved_amount_minor")
    private long savedAmountMinor;

    @SerializedName("target_on")
    private String targetOn;

    @SerializedName("description")
    private String description;

    @SerializedName("icon")
    private String icon;

    @SerializedName("priority")
    private String priority;

    @SerializedName("status")
    private String status;

    @SerializedName("include_in_total")
    private boolean includeInTotal;

    @SerializedName("created_at")
    private String createdAt;

    @SerializedName("updated_at")
    private String updatedAt;

    @SerializedName("revision")
    private long revision;

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public long getTargetAmountMinor() {
        return targetAmountMinor;
    }

    public long getSavedAmountMinor() {
        return savedAmountMinor;
    }

    public String getTargetOn() {
        return targetOn;
    }

    public String getDescription() {
        return description;
    }

    public String getIcon() {
        return icon;
    }

    public String getPriority() {
        return priority;
    }

    public String getStatus() {
        return status;
    }

    public boolean isIncludeInTotal() {
        return includeInTotal;
    }

    public String getCreatedAt() {
        return createdAt;
    }

    public String getUpdatedAt() {
        return updatedAt;
    }

    public long getRevision() {
        return revision;
    }

    /** 0..100, rounded down. */
    public int progressPercent() {
        if (targetAmountMinor <= 0) {
            return 0;
        }
        long percent = savedAmountMinor * 100L / targetAmountMinor;
        return (int) Math.max(0, Math.min(100, percent));
    }
}
