package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class VoidTransactionRequest {
    @SerializedName("operation_id")
    private final String operationId;

    public VoidTransactionRequest(String operationId) {
        this.operationId = operationId;
    }

    public String getOperationId() {
        return operationId;
    }
}
