package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

/** Response of goal deposit/withdraw: {goal, tx}. */
public final class GoalTransferResponse {
    @SerializedName("goal")
    private GoalDto goal;

    @SerializedName("tx")
    private TransactionDto tx;

    public GoalDto getGoal() {
        return goal;
    }

    public TransactionDto getTx() {
        return tx;
    }
}
