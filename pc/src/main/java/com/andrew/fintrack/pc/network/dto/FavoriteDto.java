package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class FavoriteDto {
    @SerializedName("id")
    private String id;

    @SerializedName("name")
    private String name;

    @SerializedName("type")
    private String type;

    @SerializedName("amount_minor")
    private long amountMinor;

    @SerializedName("category")
    private String category;

    @SerializedName("account_id")
    private String accountId;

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
