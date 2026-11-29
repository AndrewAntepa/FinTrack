package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

import java.util.ArrayList;
import java.util.List;

public final class GoalListResponse {
    @SerializedName("items")
    private List<GoalDto> items = new ArrayList<>();

    public List<GoalDto> getItems() {
        return items == null ? new ArrayList<>() : items;
    }
}
