package com.andrew.fintrack.intelligence.model;

public class AnomalousExpense {
    private final long txId;
    private final double amount;
    private final String category;
    private final String note;
    private final long dateTimestamp;
    private final double deviationMultiplier;
    private final String reason;

    public AnomalousExpense(long txId, double amount, String category, String note,
                            long dateTimestamp, double deviationMultiplier, String reason) {
        this.txId = txId;
        this.amount = amount;
        this.category = category;
        this.note = note;
        this.dateTimestamp = dateTimestamp;
        this.deviationMultiplier = deviationMultiplier;
        this.reason = reason;
    }

    public long getTxId() {
        return txId;
    }

    public double getAmount() {
        return amount;
    }

    public String getCategory() {
        return category;
    }

    public String getNote() {
        return note;
    }

    public long getDateTimestamp() {
        return dateTimestamp;
    }

    public double getDeviationMultiplier() {
        return deviationMultiplier;
    }

    public String getReason() {
        return reason;
    }
}
