package com.andrew.fintrack.network.dto;

import com.google.gson.annotations.SerializedName;

import java.util.ArrayList;
import java.util.List;

public class SyncPushResponse {
    @SerializedName("results")
    private List<SyncOperationResultDto> results = new ArrayList<>();

    @SerializedName("server_time")
    private String serverTime;

    public List<SyncOperationResultDto> getResults() {
        return results;
    }

    public String getServerTime() {
        return serverTime;
    }
}
