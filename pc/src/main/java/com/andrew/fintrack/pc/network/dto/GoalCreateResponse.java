package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

/** Response of POST /goals: {goal, initial_tx?}. */
public final class GoalCreateResponse {
    @SerializedName("goal")
    private GoalDto goal;

    @SerializedName("initial_tx")
    private TransactionDto initialTx;

    public GoalDto getGoal() {
        return goal;
    }

    public TransactionDto getInitialTx() {
        return initialTx;
    }
}
