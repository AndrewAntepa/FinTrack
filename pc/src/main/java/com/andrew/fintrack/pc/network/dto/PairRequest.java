package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class PairRequest {
    @SerializedName("code")
    private final String code;

    @SerializedName("device_name")
    private final String deviceName;

    @SerializedName("platform")
    private final String platform;

    public PairRequest(String code, String deviceName, String platform) {
        this.code = code;
        this.deviceName = deviceName;
        this.platform = platform;
    }

    public String getCode() {
        return code;
    }

    public String getDeviceName() {
        return deviceName;
    }

    public String getPlatform() {
        return platform;
    }
}
