package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class UpdateBudgetRequest {
    @SerializedName("category")
    private final String category;

    @SerializedName("limit_minor")
    private final long limitMinor;

    /** Empty string clears the account filter (budget applies to all accounts). */
    @SerializedName("account_id")
    private final String accountId;

    @SerializedName("is_active")
    private final boolean active;

    @SerializedName("warning_threshold_percent")
    private final int warningThresholdPercent;

    public UpdateBudgetRequest(String category, long limitMinor, String accountId,
                               boolean active, int warningThresholdPercent) {
        this.category = category;
        this.limitMinor = limitMinor;
        this.accountId = accountId;
        this.active = active;
        this.warningThresholdPercent = warningThresholdPercent;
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
}
