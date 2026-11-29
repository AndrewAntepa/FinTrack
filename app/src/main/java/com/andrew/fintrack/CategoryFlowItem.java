package com.andrew.fintrack;

public class CategoryFlowItem {
    private final String category;
    private final double totalAmount;
    private final int txCount;
    private final double percentage;

    public CategoryFlowItem(String category, double totalAmount, int txCount, double percentage) {
        this.category = category;
        this.totalAmount = totalAmount;
        this.txCount = txCount;
        this.percentage = percentage;
    }

    public String getCategory() {
        return category;
    }

    public double getTotalAmount() {
        return totalAmount;
    }

    public int getTxCount() {
        return txCount;
    }

    public double getPercentage() {
        return percentage;
    }
}
