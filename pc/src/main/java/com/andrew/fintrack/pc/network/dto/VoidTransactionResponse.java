package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class VoidTransactionResponse {
    @SerializedName("original")
    private TransactionDto original;

    @SerializedName("reversal")
    private TransactionDto reversal;

    public TransactionDto getOriginal() {
        return original;
    }

    public TransactionDto getReversal() {
        return reversal;
    }
}
