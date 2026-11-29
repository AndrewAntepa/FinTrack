package com.andrew.fintrack.network.dto;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.annotations.SerializedName;

public class SyncOperationResultDto {
    @SerializedName("operation_id")
    private String operationId;

    @SerializedName("status")
    private String status;

    @SerializedName("server_entity")
    private JsonElement serverEntity;

    @SerializedName("error")
    private String error;

    @SerializedName("message")
    private String message;

    @SerializedName("server_revision")
    private Long serverRevision;

    public String getOperationId() {
        return operationId;
    }

    public String getStatus() {
        return status;
    }

    public JsonObject getServerEntity() {
        if (serverEntity == null || serverEntity.isJsonNull() || !serverEntity.isJsonObject()) {
            return null;
        }
        return serverEntity.getAsJsonObject();
    }

    public String getError() {
        return error;
    }

    public String getMessage() {
        return message;
    }

    public Long getServerRevision() {
        return serverRevision;
    }
}
