package com.andrew.fintrack.intelligence.model;

public class RecurringStat {
    private final String category;
    private final double totalAmount;
    private final String frequency;
    private final int activeCount;

    public RecurringStat(String category, double totalAmount, String frequency, int activeCount) {
        this.category = category;
        this.totalAmount = totalAmount;
        this.frequency = frequency;
        this.activeCount = activeCount;
    }

    public String getCategory() {
        return category;
    }

    public double getTotalAmount() {
        return totalAmount;
    }

    public String getFrequency() {
        return frequency;
    }

    public int getActiveCount() {
        return activeCount;
    }
}
