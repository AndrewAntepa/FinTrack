package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

import java.util.ArrayList;
import java.util.List;

public final class FavoriteListResponse {
    @SerializedName("items")
    private List<FavoriteDto> items = new ArrayList<>();

    public List<FavoriteDto> getItems() {
        return items == null ? new ArrayList<>() : items;
    }
}
