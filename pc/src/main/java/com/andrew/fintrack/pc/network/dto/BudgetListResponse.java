package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

import java.util.ArrayList;
import java.util.List;

public final class BudgetListResponse {
    @SerializedName("items")
    private List<BudgetDto> items = new ArrayList<>();

    public List<BudgetDto> getItems() {
        return items == null ? new ArrayList<>() : items;
    }
}
