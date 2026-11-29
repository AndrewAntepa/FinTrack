package com.andrew.fintrack.network.dto;

import com.google.gson.annotations.SerializedName;

/** Request for the one-click AI analysis endpoint. */
public class AiAnalysisRequest {
    @SerializedName("period")
    private final String period;

    public AiAnalysisRequest(String period) {
        this.period = period;
    }

    public String getPeriod() {
        return period;
    }
}
