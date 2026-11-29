package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class CreateBudgetRequest {
    @SerializedName("category")
    private final String category;

    @SerializedName("limit_minor")
    private final long limitMinor;

    @SerializedName("account_id")
    private final String accountId;

    @SerializedName("is_active")
    private final Boolean active;

    @SerializedName("warning_threshold_percent")
    private final Integer warningThresholdPercent;

    public CreateBudgetRequest(String category, long limitMinor, String accountId,
                               Boolean active, Integer warningThresholdPercent) {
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

    public Boolean getActive() {
        return active;
    }

    public Integer getWarningThresholdPercent() {
        return warningThresholdPercent;
    }
}
