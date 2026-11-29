package com.andrew.fintrack.pc.network.dto;

import com.google.gson.annotations.SerializedName;

public final class AccountDto {
    @SerializedName("id")
    private String id;

    @SerializedName("name")
    private String name;

    @SerializedName("type")
    private String type;

    @SerializedName("balance_minor")
    private long balanceMinor;

    @SerializedName("credit_limit_minor")
    private Long creditLimitMinor;

    @SerializedName("description")
    private String description;

    @SerializedName("color")
    private String color;

    @SerializedName("sort_order")
    private int sortOrder;

    @SerializedName("created_at")
    private String createdAt;

    @SerializedName("updated_at")
    private String updatedAt;

    @SerializedName("revision")
    private long revision;

    public AccountDto() {
    }

    /** Convenience constructor for tests and UI previews. */
    public AccountDto(String id, String name, String type, long balanceMinor) {
        this.id = id;
        this.name = name;
        this.type = type;
        this.balanceMinor = balanceMinor;
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getType() {
        return type;
    }

    public long getBalanceMinor() {
        return balanceMinor;
    }

    public Long getCreditLimitMinor() {
        return creditLimitMinor;
    }

    public String getDescription() {
        return description;
    }

    public String getColor() {
        return color;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public String getCreatedAt() {
        return createdAt;
    }

    public String getUpdatedAt() {
        return updatedAt;
    }

    public long getRevision() {
        return revision;
    }

    public boolean isCreditCard() {
        return "credit_card".equalsIgnoreCase(type);
    }

    public String typeLabel() {
        if (type == null) {
            return "";
        }
        switch (type) {
            case "cash":
                return "Наличные";
            case "card":
                return "Карта";
            case "bank":
                return "Банковский счёт";
            case "credit_card":
                return "Кредитная карта";
            case "savings":
                return "Сбережения";
            default:
                return "Другое";
        }
    }
}
