package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class CreateGoalRequest {
    @SerializedName("name")
    private final String name;

    @SerializedName("target_amount_minor")
    private final long targetAmountMinor;

    @SerializedName("target_on")
    private final String targetOn;

    @SerializedName("description")
    private final String description;

    @SerializedName("icon")
    private final String icon;

    @SerializedName("priority")
    private final String priority;

    @SerializedName("include_in_total")
    private final Boolean includeInTotal;

    @SerializedName("initial_saved_minor")
    private final Long initialSavedMinor;

    @SerializedName("from_account_id")
    private final String fromAccountId;

    @SerializedName("operation_id")
    private final String operationId;

    public CreateGoalRequest(String name, long targetAmountMinor, String targetOn,
                             String description, String icon, String priority,
                             Boolean includeInTotal, Long initialSavedMinor,
                             String fromAccountId, String operationId) {
        this.name = name;
        this.targetAmountMinor = targetAmountMinor;
        this.targetOn = targetOn;
        this.description = description;
        this.icon = icon;
        this.priority = priority;
        this.includeInTotal = includeInTotal;
        this.initialSavedMinor = initialSavedMinor;
        this.fromAccountId = fromAccountId;
        this.operationId = operationId;
    }

    public String getName() {
        return name;
    }

    public long getTargetAmountMinor() {
        return targetAmountMinor;
    }

    public String getTargetOn() {
        return targetOn;
    }

    public String getDescription() {
        return description;
    }

    public String getIcon() {
        return icon;
    }

    public String getPriority() {
        return priority;
    }

    public Boolean getIncludeInTotal() {
        return includeInTotal;
    }

    public Long getInitialSavedMinor() {
        return initialSavedMinor;
    }

    public String getFromAccountId() {
        return fromAccountId;
    }

    public String getOperationId() {
        return operationId;
    }
}
