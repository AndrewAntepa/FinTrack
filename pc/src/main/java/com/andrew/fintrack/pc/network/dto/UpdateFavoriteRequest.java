package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class UpdateFavoriteRequest {
    @SerializedName("name")
    private final String name;

    @SerializedName("type")
    private final String type;

    @SerializedName("amount_minor")
    private final long amountMinor;

    @SerializedName("category")
    private final String category;

    @SerializedName("account_id")
    private final String accountId;

    /** Empty string clears the note. */
    @SerializedName("note")
    private final String note;

    @SerializedName("spending_type")
    private final String spendingType;

    public UpdateFavoriteRequest(String name, String type, long amountMinor, String category,
                                 String accountId, String note, String spendingType) {
        this.name = name;
        this.type = type;
        this.amountMinor = amountMinor;
        this.category = category;
        this.accountId = accountId;
        this.note = note;
        this.spendingType = spendingType;
    }

    public String getName() {
        return name;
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

    public String getNote() {
        return note;
    }

    public String getSpendingType() {
        return spendingType;
    }
}
