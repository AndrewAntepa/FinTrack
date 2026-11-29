package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

import java.util.ArrayList;
import java.util.List;

public final class AccountListResponse {
    @SerializedName("items")
    private List<AccountDto> items = new ArrayList<>();

    public List<AccountDto> getItems() {
        return items == null ? new ArrayList<>() : items;
    }
}
