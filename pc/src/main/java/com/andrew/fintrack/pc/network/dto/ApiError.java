package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class ApiError {
    @SerializedName("error")
    private String error;

    @SerializedName("message")
    private String message;

    public String getError() {
        return error;
    }

    public String getMessage() {
        return message;
    }
}
