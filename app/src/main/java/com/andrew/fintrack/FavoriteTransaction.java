package com.andrew.fintrack;

public class FavoriteTransaction {
    private final long id;
    private final String name;
    private final double amount;
    private final String type;
    private final String category;
    private final long accountId;
    private final String accountName;
    private final String note;
    private final String spendingType;

    public FavoriteTransaction(long id, String name, double amount, String type, String category,
                               long accountId, String accountName, String note, String spendingType) {
        this.id = id;
        this.name = name;
        this.amount = amount;
        this.type = type;
        this.category = category;
        this.accountId = accountId;
        this.accountName = accountName;
        this.note = note;
        this.spendingType = spendingType != null ? spendingType : "Необходимые";
    }

    public long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public double getAmount() {
        return amount;
    }

    public String getType() {
        return type;
    }

    public String getCategory() {
        return category;
    }

    public long getAccountId() {
        return accountId;
    }

    public String getAccountName() {
        return accountName;
    }

    public String getNote() {
        return note;
    }

    public String getSpendingType() {
        return spendingType;
    }
}
