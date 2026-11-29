package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class DebtRepaymentDto {
    @SerializedName("id")
    private String id;

    @SerializedName("debt_id")
    private String debtId;

    @SerializedName("account_id")
    private String accountId;

    @SerializedName("amount_minor")
    private long amountMinor;

    @SerializedName("occurred_on")
    private String occurredOn;

    @SerializedName("note")
    private String note;

    @SerializedName("operation_id")
    private String operationId;

    @SerializedName("tx_id")
    private String txId;

    @SerializedName("created_at")
    private String createdAt;

    public String getId() {
        return id;
    }

    public String getDebtId() {
        return debtId;
    }

    public String getAccountId() {
        return accountId;
    }

    public long getAmountMinor() {
        return amountMinor;
    }

    public String getOccurredOn() {
        return occurredOn;
    }

    public String getNote() {
        return note;
    }

    public String getOperationId() {
        return operationId;
    }

    public String getTxId() {
        return txId;
    }

    public String getCreatedAt() {
        return createdAt;
    }
}
