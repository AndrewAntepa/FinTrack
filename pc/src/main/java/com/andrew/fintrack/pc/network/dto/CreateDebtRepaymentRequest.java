package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class CreateDebtRepaymentRequest {
    @SerializedName("account_id")
    private final String accountId;

    @SerializedName("amount_minor")
    private final long amountMinor;

    @SerializedName("occurred_on")
    private final String occurredOn;

    @SerializedName("note")
    private final String note;

    @SerializedName("operation_id")
    private final String operationId;

    public CreateDebtRepaymentRequest(String accountId, long amountMinor, String occurredOn,
                                      String note, String operationId) {
        this.accountId = accountId;
        this.amountMinor = amountMinor;
        this.occurredOn = occurredOn;
        this.note = note;
        this.operationId = operationId;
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
}
