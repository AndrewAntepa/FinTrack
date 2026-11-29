package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

import java.util.ArrayList;
import java.util.List;

public final class TransactionListResponse {
    @SerializedName("items")
    private List<TransactionDto> items = new ArrayList<>();

    public List<TransactionDto> getItems() {
        return items == null ? new ArrayList<>() : items;
    }
}
