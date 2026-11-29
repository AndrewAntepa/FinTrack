package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class TransactionDto {
    @SerializedName("id")
    private String id;

    @SerializedName("type")
    private String type;

    @SerializedName("amount_minor")
    private long amountMinor;

    @SerializedName("account_id")
    private String accountId;

    @SerializedName("target_account_id")
    private String targetAccountId;

    @SerializedName("op_group_id")
    private String opGroupId;

    @SerializedName("category")
    private String category;

    @SerializedName("note")
    private String note;

    @SerializedName("occurred_on")
    private String occurredOn;

    @SerializedName("spending_type")
    private String spendingType;

    @SerializedName("is_recurring")
    private boolean recurring;

    @SerializedName("operation_id")
    private String operationId;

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

    public String getAccountId() {
        return accountId;
    }

    public String getTargetAccountId() {
        return targetAccountId;
    }

    public String getOpGroupId() {
        return opGroupId;
    }

    public String getCategory() {
        return category;
    }

    public String getNote() {
        return note;
    }

    public String getOccurredOn() {
        return occurredOn;
    }

    public String getSpendingType() {
        return spendingType;
    }

    public boolean isRecurring() {
        return recurring;
    }

    public String getOperationId() {
        return operationId;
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
