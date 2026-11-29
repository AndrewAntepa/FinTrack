package com.andrew.fintrack.network.dto;

import com.google.gson.annotations.SerializedName;

import java.util.ArrayList;
import java.util.List;

public class SyncPushRequest {
    @SerializedName("device_id")
    private String deviceId;

    @SerializedName("operations")
    private List<SyncOperationDto> operations = new ArrayList<>();

    public SyncPushRequest() {
    }

    public SyncPushRequest(List<SyncOperationDto> operations) {
        this.operations = operations;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(String deviceId) {
        this.deviceId = deviceId;
    }

    public List<SyncOperationDto> getOperations() {
        return operations;
    }

    public void setOperations(List<SyncOperationDto> operations) {
        this.operations = operations;
    }
}
