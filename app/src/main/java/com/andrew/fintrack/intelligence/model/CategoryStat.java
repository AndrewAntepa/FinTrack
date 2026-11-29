package com.andrew.fintrack.intelligence.model;

public class CategoryStat {
    private final String categoryName;
    private final double totalAmount;
    private final double percentageShare;
    private final int txCount;
    private final double momChangePercent;

    public CategoryStat(String categoryName, double totalAmount, double percentageShare, int txCount, double momChangePercent) {
        this.categoryName = categoryName;
        this.totalAmount = totalAmount;
        this.percentageShare = percentageShare;
        this.txCount = txCount;
        this.momChangePercent = momChangePercent;
    }

    public String getCategoryName() {
        return categoryName;
    }

    public double getTotalAmount() {
        return totalAmount;
    }

    public double getPercentageShare() {
        return percentageShare;
    }

    public int getTxCount() {
        return txCount;
    }

    public double getMomChangePercent() {
        return momChangePercent;
    }
}
