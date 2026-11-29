package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

import java.util.ArrayList;
import java.util.List;

public final class RecurringListResponse {
    @SerializedName("items")
    private List<RecurringDto> items = new ArrayList<>();

    public List<RecurringDto> getItems() {
        return items == null ? new ArrayList<>() : items;
    }
}
