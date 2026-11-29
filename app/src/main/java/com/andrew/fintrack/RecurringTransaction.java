package com.andrew.fintrack;

public class RecurringTransaction {
    private final long id;
    private final double amount;
    private final String type;
    private final String category;
    private final String note;
    private final long accountId;
    private final String accountName;
    private final String frequency;
    private final long startDate;
    private final long endDate;
    private final long nextDate;
    private final long lastDate;
    private final boolean isActive;

    public RecurringTransaction(long id, double amount, String type, String category, String note,
                                long accountId, String accountName, String frequency,
                                long startDate, long endDate, long nextDate, long lastDate, boolean isActive) {
        this.id = id;
        this.amount = amount;
        this.type = type;
        this.category = category;
        this.note = note;
        this.accountId = accountId;
        this.accountName = accountName;
        this.frequency = frequency;
        this.startDate = startDate;
        this.endDate = endDate;
        this.nextDate = nextDate;
        this.lastDate = lastDate;
        this.isActive = isActive;
    }

    public long getId() {
        return id;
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

    public String getNote() {
        return note;
    }

    public long getAccountId() {
        return accountId;
    }

    public String getAccountName() {
        return accountName;
    }

    public String getFrequency() {
        return frequency;
    }

    public long getStartDate() {
        return startDate;
    }

    public long getEndDate() {
        return endDate;
    }

    public long getNextDate() {
        return nextDate;
    }

    public long getLastDate() {
        return lastDate;
    }

    public boolean isActive() {
        return isActive;
    }
}
