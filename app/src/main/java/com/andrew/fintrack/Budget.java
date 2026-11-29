package com.andrew.fintrack;

public class Budget {
    private final long id;
    private final String category;
    private final double limitAmount;
    private final long accountId;
    private final String accountName;
    private final boolean isEnabled;
    private final int alertThreshold;

    public Budget(long id, String category, double limitAmount, long accountId,
                  String accountName, boolean isEnabled, int alertThreshold) {
        this.id = id;
        this.category = category;
        this.limitAmount = limitAmount;
        this.accountId = accountId;
        this.accountName = accountName;
        this.isEnabled = isEnabled;
        this.alertThreshold = alertThreshold;
    }

    public long getId() {
        return id;
    }

    public String getCategory() {
        return category;
    }

    public double getLimitAmount() {
        return limitAmount;
    }

    public long getAccountId() {
        return accountId;
    }

    public String getAccountName() {
        return accountName;
    }

    public boolean isEnabled() {
        return isEnabled;
    }

    public int getAlertThreshold() {
        return alertThreshold;
    }
}
