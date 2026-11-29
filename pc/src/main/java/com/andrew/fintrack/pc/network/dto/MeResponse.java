package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class MeResponse {
    @SerializedName("user_id")
    private String userId;

    @SerializedName("device_id")
    private String deviceId;

    @SerializedName("device_name")
    private String deviceName;

    @SerializedName("platform")
    private String platform;

    public String getUserId() {
        return userId;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public String getDeviceName() {
        return deviceName;
    }

    public String getPlatform() {
        return platform;
    }
}
