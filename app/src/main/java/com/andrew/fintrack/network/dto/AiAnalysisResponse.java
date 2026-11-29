package com.andrew.fintrack.network.dto;

import com.google.gson.annotations.SerializedName;

/** Response from POST /ai/analysis. */
public class AiAnalysisResponse {
    @SerializedName("analysis")
    private String analysis;

    @SerializedName("model")
    private String model;

    @SerializedName("latency_ms")
    private long latencyMs;

    @SerializedName("period")
    private String period;

    @SerializedName("fallback")
    private boolean fallback;

    @SerializedName("reason")
    private String reason;

    public String getAnalysis() {
        return analysis;
    }

    public String getModel() {
        return model;
    }

    public long getLatencyMs() {
        return latencyMs;
    }

    public String getPeriod() {
        return period;
    }

    public boolean isFallback() {
        return fallback;
    }

    public String getReason() {
        return reason;
    }
}
