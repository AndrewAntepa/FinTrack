package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class TransferResponse {
    @SerializedName("out")
    private TransactionDto out;

    @SerializedName("in")
    private TransactionDto in;

    public TransactionDto getOut() {
        return out;
    }

    public TransactionDto getIn() {
        return in;
    }
}
