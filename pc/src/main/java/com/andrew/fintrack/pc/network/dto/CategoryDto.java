package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class CategoryDto {
    @SerializedName("id")
    private String id;

    @SerializedName("name")
    private String name;

    @SerializedName("type")
    private String type;

    @SerializedName("icon")
    private String icon;

    @SerializedName("color")
    private String color;

    @SerializedName("sort_order")
    private int sortOrder;

    @SerializedName("revision")
    private long revision;

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getType() {
        return type;
    }

    public String getIcon() {
        return icon;
    }

    public String getColor() {
        return color;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public long getRevision() {
        return revision;
    }
}
