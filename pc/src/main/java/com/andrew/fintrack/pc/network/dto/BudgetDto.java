package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class BudgetDto {
    @SerializedName("id")
    private String id;

    @SerializedName("category")
    private String category;

    @SerializedName("limit_minor")
    private long limitMinor;

    @SerializedName("account_id")
    private String accountId;

    @SerializedName("is_active")
    private boolean active;

    @SerializedName("warning_threshold_percent")
    private int warningThresholdPercent;

    @SerializedName("created_at")
    private String createdAt;

    @SerializedName("updated_at")
    private String updatedAt;

    @SerializedName("revision")
    private long revision;

    public String getId() {
        return id;
    }

    public String getCategory() {
        return category;
    }

    public long getLimitMinor() {
        return limitMinor;
    }

    public String getAccountId() {
        return accountId;
    }

    public boolean isActive() {
        return active;
    }

    public int getWarningThresholdPercent() {
        return warningThresholdPercent;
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
}
