package com.andrew.fintrack.intelligence.model;

import java.util.ArrayList;
import java.util.List;

public class FinancialAnalysis {
    private final double totalIncome;
    private final double totalExpenses;
    private final double netBalance;
    private final double savingsRate;
    private final double avgDailySpending;
    private final double avgMonthlySpending;
    private final List<CategoryStat> topCategories;
    private final List<AnomalousExpense> unusualTransactions;
    private final List<RecurringStat> recurringExpenses;
    private final PeriodComparisonStat periodComparison;
    private final List<MonthlyTrendStat> monthlyTrend;
    private final int totalTxCount;
    private final boolean hasSufficientData;
    private final String dataNote;

    public FinancialAnalysis(double totalIncome, double totalExpenses, double netBalance,
                             double savingsRate, double avgDailySpending, double avgMonthlySpending,
                             List<CategoryStat> topCategories, List<AnomalousExpense> unusualTransactions,
                             List<RecurringStat> recurringExpenses, PeriodComparisonStat periodComparison,
                             List<MonthlyTrendStat> monthlyTrend, int totalTxCount,
                             boolean hasSufficientData, String dataNote) {
        this.totalIncome = totalIncome;
        this.totalExpenses = totalExpenses;
        this.netBalance = netBalance;
        this.savingsRate = savingsRate;
        this.avgDailySpending = avgDailySpending;
        this.avgMonthlySpending = avgMonthlySpending;
        this.topCategories = topCategories != null ? topCategories : new ArrayList<>();
        this.unusualTransactions = unusualTransactions != null ? unusualTransactions : new ArrayList<>();
        this.recurringExpenses = recurringExpenses != null ? recurringExpenses : new ArrayList<>();
        this.periodComparison = periodComparison;
        this.monthlyTrend = monthlyTrend != null ? monthlyTrend : new ArrayList<>();
        this.totalTxCount = totalTxCount;
        this.hasSufficientData = hasSufficientData;
        this.dataNote = dataNote != null ? dataNote : "";
    }

    public double getTotalIncome() {
        return totalIncome;
    }

    public double getTotalExpenses() {
        return totalExpenses;
    }

    public double getNetBalance() {
        return netBalance;
    }

    public double getSavingsRate() {
        return savingsRate;
    }

    public double getAvgDailySpending() {
        return avgDailySpending;
    }

    public double getAvgMonthlySpending() {
        return avgMonthlySpending;
    }

    public List<CategoryStat> getTopCategories() {
        return topCategories;
    }

    public List<AnomalousExpense> getUnusualTransactions() {
        return unusualTransactions;
    }

    public List<RecurringStat> getRecurringExpenses() {
        return recurringExpenses;
    }

    public PeriodComparisonStat getPeriodComparison() {
        return periodComparison;
    }

    public List<MonthlyTrendStat> getMonthlyTrend() {
        return monthlyTrend;
    }

    public int getTotalTxCount() {
        return totalTxCount;
    }

    public boolean isHasSufficientData() {
        return hasSufficientData;
    }

    public String getDataNote() {
        return dataNote;
    }
}
