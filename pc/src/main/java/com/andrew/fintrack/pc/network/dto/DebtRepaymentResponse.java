package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class DebtRepaymentResponse {
    @SerializedName("debt")
    private DebtDto debt;

    @SerializedName("repayment")
    private DebtRepaymentDto repayment;

    @SerializedName("tx")
    private TransactionDto tx;

    public DebtDto getDebt() {
        return debt;
    }

    public DebtRepaymentDto getRepayment() {
        return repayment;
    }

    public TransactionDto getTx() {
        return tx;
    }
}
