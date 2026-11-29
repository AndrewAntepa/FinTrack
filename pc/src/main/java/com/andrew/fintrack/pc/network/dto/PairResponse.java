package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class PairResponse {
    @SerializedName("device_id")
    private String deviceId;

    @SerializedName("user_id")
    private String userId;

    @SerializedName("token")
    private String token;

    public String getDeviceId() {
        return deviceId;
    }

    public String getUserId() {
        return userId;
    }

    public String getToken() {
        return token;
    }
}
