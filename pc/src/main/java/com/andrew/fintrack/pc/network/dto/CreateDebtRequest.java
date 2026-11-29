package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class CreateDebtRequest {
    @SerializedName("counterparty")
    private final String counterparty;

    @SerializedName("direction")
    private final String direction;

    @SerializedName("original_amount_minor")
    private final long originalAmountMinor;

    @SerializedName("description")
    private final String description;

    @SerializedName("due_on")
    private final String dueOn;

    public CreateDebtRequest(String counterparty, String direction, long originalAmountMinor,
                             String description, String dueOn) {
        this.counterparty = counterparty;
        this.direction = direction;
        this.originalAmountMinor = originalAmountMinor;
        this.description = description;
        this.dueOn = dueOn;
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

    public String getDescription() {
        return description;
    }

    public String getDueOn() {
        return dueOn;
    }
}
