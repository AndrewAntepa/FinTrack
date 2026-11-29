package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class CreateTransferRequest {
    @SerializedName("from_account_id")
    private final String fromAccountId;

    @SerializedName("to_account_id")
    private final String toAccountId;

    @SerializedName("amount_minor")
    private final long amountMinor;

    @SerializedName("occurred_on")
    private final String occurredOn;

    @SerializedName("note")
    private final String note;

    @SerializedName("operation_id")
    private final String operationId;

    public CreateTransferRequest(String fromAccountId, String toAccountId, long amountMinor,
                                 String occurredOn, String note, String operationId) {
        this.fromAccountId = fromAccountId;
        this.toAccountId = toAccountId;
        this.amountMinor = amountMinor;
        this.occurredOn = occurredOn;
        this.note = note;
        this.operationId = operationId;
    }

    public String getFromAccountId() {
        return fromAccountId;
    }

    public String getToAccountId() {
        return toAccountId;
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
