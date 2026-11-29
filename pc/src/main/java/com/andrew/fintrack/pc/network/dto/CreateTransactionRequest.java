package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class CreateTransactionRequest {
    @SerializedName("type")
    private final String type;

    @SerializedName("amount_minor")
    private final long amountMinor;

    @SerializedName("account_id")
    private final String accountId;

    @SerializedName("category")
    private final String category;

    @SerializedName("note")
    private final String note;

    @SerializedName("occurred_on")
    private final String occurredOn;

    @SerializedName("spending_type")
    private final String spendingType;

    @SerializedName("operation_id")
    private final String operationId;

    public CreateTransactionRequest(String type, long amountMinor, String accountId, String category,
                                    String note, String occurredOn, String spendingType,
                                    String operationId) {
        this.type = type;
        this.amountMinor = amountMinor;
        this.accountId = accountId;
        this.category = category;
        this.note = note;
        this.occurredOn = occurredOn;
        this.spendingType = spendingType;
        this.operationId = operationId;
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

    public String getOperationId() {
        return operationId;
    }
}
