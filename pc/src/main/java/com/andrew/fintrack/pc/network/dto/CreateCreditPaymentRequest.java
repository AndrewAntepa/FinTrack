package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class CreateCreditPaymentRequest {
    @SerializedName("from_account_id")
    private final String fromAccountId;

    @SerializedName("credit_account_id")
    private final String creditAccountId;

    @SerializedName("amount_minor")
    private final long amountMinor;

    @SerializedName("occurred_on")
    private final String occurredOn;

    @SerializedName("note")
    private final String note;

    @SerializedName("operation_id")
    private final String operationId;

    public CreateCreditPaymentRequest(String fromAccountId, String creditAccountId, long amountMinor,
                                      String occurredOn, String note, String operationId) {
        this.fromAccountId = fromAccountId;
        this.creditAccountId = creditAccountId;
        this.amountMinor = amountMinor;
        this.occurredOn = occurredOn;
        this.note = note;
        this.operationId = operationId;
    }

    public String getFromAccountId() {
        return fromAccountId;
    }

    public String getCreditAccountId() {
        return creditAccountId;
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
