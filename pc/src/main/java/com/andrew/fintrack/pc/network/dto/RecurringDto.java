package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class RecurringDto {
    @SerializedName("id")
    private String id;

    @SerializedName("type")
    private String type;

    @SerializedName("amount_minor")
    private long amountMinor;

    @SerializedName("category")
    private String category;

    @SerializedName("account_id")
    private String accountId;

    @SerializedName("frequency")
    private String frequency;

    @SerializedName("start_on")
    private String startOn;

    @SerializedName("end_on")
    private String endOn;

    @SerializedName("next_run_on")
    private String nextRunOn;

    @SerializedName("last_run_on")
    private String lastRunOn;

    @SerializedName("is_active")
    private boolean active;

    @SerializedName("note")
    private String note;

    @SerializedName("spending_type")
    private String spendingType;

    @SerializedName("created_at")
    private String createdAt;

    @SerializedName("updated_at")
    private String updatedAt;

    @SerializedName("revision")
    private long revision;

    public String getId() {
        return id;
    }

    public String getType() {
        return type;
    }

    public long getAmountMinor() {
        return amountMinor;
    }

    public String getCategory() {
        return category;
    }

    public String getAccountId() {
        return accountId;
    }

    public String getFrequency() {
        return frequency;
    }

    public String getStartOn() {
        return startOn;
    }

    public String getEndOn() {
        return endOn;
    }

    public String getNextRunOn() {
        return nextRunOn;
    }

    public String getLastRunOn() {
        return lastRunOn;
    }

    public boolean isActive() {
        return active;
    }

    public String getNote() {
        return note;
    }

    public String getSpendingType() {
        return spendingType;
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
