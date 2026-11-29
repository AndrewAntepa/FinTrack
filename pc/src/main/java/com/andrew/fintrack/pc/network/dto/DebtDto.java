package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class DebtDto {
    @SerializedName("id")
    private String id;

    @SerializedName("counterparty")
    private String counterparty;

    @SerializedName("direction")
    private String direction;

    @SerializedName("original_amount_minor")
    private long originalAmountMinor;

    @SerializedName("remaining_amount_minor")
    private long remainingAmountMinor;

    @SerializedName("description")
    private String description;

    @SerializedName("due_on")
    private String dueOn;

    @SerializedName("created_at")
    private String createdAt;

    @SerializedName("updated_at")
    private String updatedAt;

    @SerializedName("revision")
    private long revision;

    public String getId() {
        return id;
    }

    public String getCounterparty() {
        return counterparty;
    }

    public String getDirection() {
        return direction;
    }

    public long getOriginalAmountMinor() {
        return originalAmountMinor;
    }

    public long getRemainingAmountMinor() {
        return remainingAmountMinor;
    }

    public String getDescription() {
        return description;
    }

    public String getDueOn() {
        return dueOn;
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
