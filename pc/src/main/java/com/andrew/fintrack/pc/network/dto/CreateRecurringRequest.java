package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class CreateRecurringRequest {
    @SerializedName("type")
    private final String type;

    @SerializedName("amount_minor")
    private final long amountMinor;

    @SerializedName("category")
    private final String category;

    @SerializedName("account_id")
    private final String accountId;

    @SerializedName("frequency")
    private final String frequency;

    @SerializedName("start_on")
    private final String startOn;

    @SerializedName("end_on")
    private final String endOn;

    @SerializedName("note")
    private final String note;

    @SerializedName("spending_type")
    private final String spendingType;

    public CreateRecurringRequest(String type, long amountMinor, String category, String accountId,
                                  String frequency, String startOn, String endOn, String note,
                                  String spendingType) {
        this.type = type;
        this.amountMinor = amountMinor;
        this.category = category;
        this.accountId = accountId;
        this.frequency = frequency;
        this.startOn = startOn;
        this.endOn = endOn;
        this.note = note;
        this.spendingType = spendingType;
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

    public String getNote() {
        return note;
    }

    public String getSpendingType() {
        return spendingType;
    }
}
