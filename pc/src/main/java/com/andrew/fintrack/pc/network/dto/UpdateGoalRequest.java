package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class UpdateGoalRequest {
    @SerializedName("name")
    private final String name;

    @SerializedName("target_amount_minor")
    private final long targetAmountMinor;

    /** Empty string clears the target date. */
    @SerializedName("target_on")
    private final String targetOn;

    /** Empty string clears the description. */
    @SerializedName("description")
    private final String description;

    @SerializedName("icon")
    private final String icon;

    @SerializedName("priority")
    private final String priority;

    @SerializedName("include_in_total")
    private final boolean includeInTotal;

    public UpdateGoalRequest(String name, long targetAmountMinor, String targetOn,
                             String description, String icon, String priority,
                             boolean includeInTotal) {
        this.name = name;
        this.targetAmountMinor = targetAmountMinor;
        this.targetOn = targetOn;
        this.description = description;
        this.icon = icon;
        this.priority = priority;
        this.includeInTotal = includeInTotal;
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

    public boolean isIncludeInTotal() {
        return includeInTotal;
    }
}
