package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class UpdateRecurringRequest {
    @SerializedName("amount_minor")
    private final Long amountMinor;

    @SerializedName("category")
    private final String category;

    @SerializedName("account_id")
    private final String accountId;

    @SerializedName("frequency")
    private final String frequency;

    @SerializedName("start_on")
    private final String startOn;

    /** Empty string clears the end date. */
    @SerializedName("end_on")
    private final String endOn;

    @SerializedName("is_active")
    private final Boolean active;

    @SerializedName("note")
    private final String note;

    @SerializedName("spending_type")
    private final String spendingType;

    public UpdateRecurringRequest(Long amountMinor, String category, String accountId,
                                  String frequency, String startOn, String endOn,
                                  Boolean active, String note, String spendingType) {
        this.amountMinor = amountMinor;
        this.category = category;
        this.accountId = accountId;
        this.frequency = frequency;
        this.startOn = startOn;
        this.endOn = endOn;
        this.active = active;
        this.note = note;
        this.spendingType = spendingType;
    }

    public Long getAmountMinor() {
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

    public Boolean getActive() {
        return active;
    }

    public String getNote() {
        return note;
    }

    public String getSpendingType() {
        return spendingType;
    }
}
