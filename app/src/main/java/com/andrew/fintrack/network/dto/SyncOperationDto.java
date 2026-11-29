package com.andrew.fintrack.network.dto;

import com.google.gson.JsonObject;
import com.google.gson.annotations.SerializedName;

public class SyncOperationDto {
    @SerializedName("operation_id")
    private String operationId;

    @SerializedName("entity")
    private String entity;

    @SerializedName("action")
    private String action;

    @SerializedName("base_revision")
    private Long baseRevision;

    @SerializedName("client_updated_at")
    private String clientUpdatedAt;

    @SerializedName("data")
    private JsonObject data;

    public SyncOperationDto() {
    }

    public SyncOperationDto(String operationId, String entity, String action, Long baseRevision,
                            String clientUpdatedAt, JsonObject data) {
        this.operationId = operationId;
        this.entity = entity;
        this.action = action;
        this.baseRevision = baseRevision;
        this.clientUpdatedAt = clientUpdatedAt;
        this.data = data;
    }

    public String getOperationId() {
        return operationId;
    }

    public String getEntity() {
        return entity;
    }

    public String getAction() {
        return action;
    }

    public Long getBaseRevision() {
        return baseRevision;
    }

    public String getClientUpdatedAt() {
        return clientUpdatedAt;
    }

    public JsonObject getData() {
        return data;
    }
}
