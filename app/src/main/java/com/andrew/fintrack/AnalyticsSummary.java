package com.andrew.fintrack;

public class AnalyticsSummary {
    private final double totalIncome;
    private final double totalExpense;
    private final double netResult;
    private final double avgDailySpending;
    private final String largestCategoryName;
    private final double largestCategoryAmount;
    private final String largestExpenseCategory;
    private final double largestExpenseAmount;

    public AnalyticsSummary(double totalIncome, double totalExpense, double netResult,
                            double avgDailySpending, String largestCategoryName, double largestCategoryAmount,
                            String largestExpenseCategory, double largestExpenseAmount) {
        this.totalIncome = totalIncome;
        this.totalExpense = totalExpense;
        this.netResult = netResult;
        this.avgDailySpending = avgDailySpending;
        this.largestCategoryName = largestCategoryName;
        this.largestCategoryAmount = largestCategoryAmount;
        this.largestExpenseCategory = largestExpenseCategory;
        this.largestExpenseAmount = largestExpenseAmount;
    }

    public double getTotalIncome() {
        return totalIncome;
    }

    public double getTotalExpense() {
        return totalExpense;
    }

    public double getNetResult() {
        return netResult;
    }

    public double getAvgDailySpending() {
        return avgDailySpending;
    }

    public String getLargestCategoryName() {
        return largestCategoryName;
    }

    public double getLargestCategoryAmount() {
        return largestCategoryAmount;
    }

    public String getLargestExpenseCategory() {
        return largestExpenseCategory;
    }

    public double getLargestExpenseAmount() {
        return largestExpenseAmount;
    }
}
