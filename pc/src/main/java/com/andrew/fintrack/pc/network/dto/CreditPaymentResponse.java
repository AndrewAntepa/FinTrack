package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class CreditPaymentResponse {
    @SerializedName("tx")
    private TransactionDto tx;

    public TransactionDto getTx() {
        return tx;
    }
}
