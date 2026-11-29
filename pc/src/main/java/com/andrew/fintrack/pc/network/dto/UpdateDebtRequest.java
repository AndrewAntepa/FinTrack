package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class UpdateDebtRequest {
    @SerializedName("counterparty")
    private final String counterparty;

    /** Empty string clears the description. */
    @SerializedName("description")
    private final String description;

    /** Empty string clears the due date. */
    @SerializedName("due_on")
    private final String dueOn;

    public UpdateDebtRequest(String counterparty, String description, String dueOn) {
        this.counterparty = counterparty;
        this.description = description;
        this.dueOn = dueOn;
    }

    public String getCounterparty() {
        return counterparty;
    }

    public String getDescription() {
        return description;
    }

    public String getDueOn() {
        return dueOn;
    }
}
