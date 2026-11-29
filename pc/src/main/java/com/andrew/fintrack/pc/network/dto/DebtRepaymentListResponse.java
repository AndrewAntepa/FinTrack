package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

import java.util.ArrayList;
import java.util.List;

public final class DebtRepaymentListResponse {
    @SerializedName("items")
    private List<DebtRepaymentDto> items = new ArrayList<>();

    public List<DebtRepaymentDto> getItems() {
        return items == null ? new ArrayList<>() : items;
    }
}
