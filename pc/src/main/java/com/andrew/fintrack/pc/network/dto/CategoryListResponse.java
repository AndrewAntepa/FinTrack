package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

import java.util.ArrayList;
import java.util.List;

public final class CategoryListResponse {
    @SerializedName("items")
    private List<CategoryDto> items = new ArrayList<>();

    public List<CategoryDto> getItems() {
        return items;
    }
}
