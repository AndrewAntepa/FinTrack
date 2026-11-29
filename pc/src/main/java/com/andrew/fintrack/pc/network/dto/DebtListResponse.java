package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

import java.util.ArrayList;
import java.util.List;

public final class DebtListResponse {
    @SerializedName("items")
    private List<DebtDto> items = new ArrayList<>();

    public List<DebtDto> getItems() {
        return items == null ? new ArrayList<>() : items;
    }
}
